package ai.dashaun.kirinuki.candidate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.common.KirinukiException;
import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;
import ai.dashaun.kirinuki.media.AudioFeatures;
import ai.dashaun.kirinuki.media.Silence;
import tools.jackson.databind.ObjectMapper;

@Component
public class CandidateGenerator {

    private static final Logger log = LoggerFactory.getLogger(CandidateGenerator.class);

    private final KirinukiPipelineProperties properties;
    private final ObjectMapper objectMapper;
    private final TranscriptReader transcriptReader;

    public CandidateGenerator(KirinukiPipelineProperties properties, ObjectMapper objectMapper,
            TranscriptReader transcriptReader) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.transcriptReader = transcriptReader;
    }

    public void generate(Path transcript, Path audioFeaturesFile, Path target) {
        List<Word> words = transcriptReader.readWords(transcript);
        List<Silence> silences = readSilences(audioFeaturesFile);
        List<Segment> segments = splitIntoSegments(words, silences);
        List<Candidate> candidates = window(segments);
        write(candidates, target);
    }

    private List<Segment> splitIntoSegments(List<Word> words, List<Silence> silences) {
        TreeSet<Integer> boundaries = new TreeSet<>();
        Set<Integer> sentenceBoundaries = new TreeSet<>();
        for (int index = 0; index < words.size(); index++) {
            if (endsSentence(words.get(index).text())) {
                boundaries.add(index);
                sentenceBoundaries.add(index);
            }
        }
        for (Silence silence : silences) {
            if (containsSpeech(words, silence)) {
                continue;
            }
            int index = lastWordEndingBefore(words, (silence.start() + silence.end()) / 2);
            if (index >= 0) {
                boundaries.add(index);
            }
        }
        boundaries.add(words.size() - 1);

        List<Segment> segments = new ArrayList<>();
        int firstIndex = 0;
        for (int lastIndex : boundaries) {
            if (lastIndex < firstIndex) {
                continue;
            }
            segments.add(segmentOf(words, firstIndex, lastIndex, sentenceBoundaries.contains(lastIndex)));
            firstIndex = lastIndex + 1;
        }
        return segments;
    }

    private int lastWordEndingBefore(List<Word> words, double time) {
        int found = -1;
        for (int index = 0; index < words.size(); index++) {
            if (words.get(index).end() <= time) {
                found = index;
            } else {
                break;
            }
        }
        return found;
    }

    private boolean containsSpeech(List<Word> words, Silence silence) {
        return words.stream().anyMatch(word -> {
            double midpoint = (word.start() + word.end()) / 2.0;
            return midpoint >= silence.start() && midpoint <= silence.end();
        });
    }

    private boolean endsSentence(String word) {
        String trimmed = word.strip();
        return trimmed.endsWith(".") || trimmed.endsWith("?") || trimmed.endsWith("!");
    }

    private Segment segmentOf(List<Word> words, int firstIndex, int lastIndex, boolean sentenceEnd) {
        StringBuilder text = new StringBuilder();
        for (int index = firstIndex; index <= lastIndex; index++) {
            text.append(words.get(index).text());
        }
        return new Segment(firstIndex, lastIndex, words.get(firstIndex).start(), words.get(lastIndex).end(),
                text.toString().strip(), sentenceEnd);
    }

    private static final Set<String> WEAK_OPENINGS = Set.of(
            "and", "so", "but", "yeah", "um", "uh", "like", "well", "right");
    private static final Set<String> WEAK_ENDINGS = Set.of(
            "and", "so", "but", "because", "if", "the", "a", "an", "to", "of", "with", "that");
    private static final List<String> CONCRETE_MARKERS = List.of(
            "because", "for example", "how to", "the reason", "mistake", "fix", "avoid", "should");

    private List<Candidate> window(List<Segment> segments) {
        List<Group> groups = groups(segments);
        List<Group> kept = shortlist(groups, segments, properties.candidates().maxCandidates());

        List<Candidate> candidates = new ArrayList<>();
        for (Group group : kept) {
            candidates.add(candidateOf(candidates.size(), segments, group.start(), group.shortEnd()));
            if (group.hasLongWindow()) {
                candidates.add(candidateOf(candidates.size(), segments, group.start(), group.longEnd()));
            }
        }
        return candidates;
    }

    private List<Group> groups(List<Segment> segments) {
        double minimum = properties.candidates().minDuration().toNanos() / 1_000_000_000.0;
        double maximum = properties.candidates().maxDuration().toNanos() / 1_000_000_000.0;
        List<Group> groups = new ArrayList<>();
        boolean hasSentences = segments.stream().anyMatch(Segment::sentenceEnd);
        int[] nextSentenceEnd = new int[segments.size() + 1];
        int next = -1;
        for (int index = segments.size() - 1; index >= 0; index--) {
            if (segments.get(index).sentenceEnd()) {
                next = index;
            }
            nextSentenceEnd[index] = next;
        }

        for (int start = 0; start < segments.size(); start++) {
            if (hasSentences && start > 0 && !segments.get(start - 1).sentenceEnd()) {
                continue;
            }
            int shortEnd = start;
            while (shortEnd < segments.size()
                    && segments.get(shortEnd).end() - segments.get(start).start() < minimum) {
                shortEnd++;
            }
            if (shortEnd >= segments.size()) {
                break;
            }
            boolean needsSentenceEnd = hasSentences && nextSentenceEnd[start] >= 0;
            if (needsSentenceEnd && nextSentenceEnd[shortEnd] >= 0) {
                shortEnd = nextSentenceEnd[shortEnd];
            }
            int longEnd = shortEnd;
            for (int end = shortEnd + 1; end < segments.size()
                    && segments.get(end).end() - segments.get(start).start() <= maximum; end++) {
                if (!needsSentenceEnd || segments.get(end).sentenceEnd()) {
                    longEnd = end;
                }
            }
            groups.add(new Group(start, shortEnd, longEnd));
        }
        return groups;
    }

    private List<Group> shortlist(List<Group> groups, List<Segment> segments, int limit) {
        int groupLimit = Math.max(1, limit / 2);
        if (groups.size() <= groupLimit) {
            return groups;
        }
        log.info("Shortlisting {} candidate groups to {} spread across the transcript", groups.size(), groupLimit);
        List<Group> kept = new ArrayList<>(groupLimit);
        double step = (double) groups.size() / groupLimit;
        for (int index = 0; index < groupLimit; index++) {
            int from = (int) (index * step);
            int to = Math.min(groups.size(), (int) ((index + 1) * step));
            Group best = groups.get(from);
            int bestQuality = localQuality(best, segments);
            for (int candidate = from + 1; candidate < to; candidate++) {
                Group group = groups.get(candidate);
                int quality = localQuality(group, segments);
                if (quality > bestQuality) {
                    best = group;
                    bestQuality = quality;
                }
            }
            kept.add(best);
        }
        return kept;
    }

    private int localQuality(Group group, List<Segment> segments) {
        String text = textOf(segments, group.start(), group.longEnd());
        String lower = text.toLowerCase();
        String[] words = lower.split("\\s+");
        int quality = endsSentence(text) ? 2 : -2;
        if (WEAK_OPENINGS.contains(normalisedWord(words[0]))) {
            quality -= 3;
        }
        if (WEAK_ENDINGS.contains(normalisedWord(words[words.length - 1]))) {
            quality -= 3;
        }
        int question = text.indexOf('?');
        if (question >= 0 && question < 120) {
            quality += 2;
        }
        if (text.matches(".*\\d.*")) {
            quality++;
        }
        for (String marker : CONCRETE_MARKERS) {
            if (lower.contains(marker)) {
                quality++;
            }
        }
        return quality;
    }

    private String normalisedWord(String word) {
        return word.replaceAll("^\\p{P}+|\\p{P}+$", "");
    }

    private Candidate candidateOf(int id, List<Segment> segments, int start, int end) {
        Segment first = segments.get(start);
        Segment last = segments.get(end);
        return new Candidate(id, first.start(), last.end(), first.firstWordIndex(), last.lastWordIndex(),
                textOf(segments, start, end));
    }

    private String textOf(List<Segment> segments, int start, int end) {
        StringBuilder text = new StringBuilder();
        for (int index = start; index <= end; index++) {
            text.append(text.isEmpty() ? "" : " ").append(segments.get(index).text());
        }
        return text.toString();
    }

    private void write(List<Candidate> candidates, Path target) {
        try {
            Files.writeString(target, objectMapper.writeValueAsString(candidates));
        } catch (IOException exception) {
            throw new KirinukiException("Could not write candidates to " + target, exception);
        }
    }

    private List<Silence> readSilences(Path audioFeaturesFile) {
        if (!Files.exists(audioFeaturesFile)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(Files.readString(audioFeaturesFile), AudioFeatures.class).silences();
        } catch (IOException exception) {
            throw new KirinukiException("Could not read audio features " + audioFeaturesFile, exception);
        }
    }

    private record Group(int start, int shortEnd, int longEnd) {
        boolean hasLongWindow() {
            return longEnd != shortEnd;
        }
    }

    private record Segment(int firstWordIndex, int lastWordIndex, double start, double end, String text,
            boolean sentenceEnd) {
    }
}
