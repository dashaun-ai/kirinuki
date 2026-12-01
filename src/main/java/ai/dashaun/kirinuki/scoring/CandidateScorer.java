package ai.dashaun.kirinuki.scoring;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.candidate.Candidate;
import ai.dashaun.kirinuki.common.KirinukiException;
import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;
import ai.dashaun.kirinuki.config.KirinukiPipelineProperties.Scoring.Weights;
import ai.dashaun.kirinuki.media.AudioFeatures;
import ai.dashaun.kirinuki.pipeline.Artifacts;
import ai.dashaun.kirinuki.vision.FaceTracks;
import ai.dashaun.kirinuki.vision.ScreenAnalysis;
import ai.dashaun.kirinuki.vision.SpeakerSegments;
import ai.dashaun.kirinuki.vision.VisualFeatures;
import ai.dashaun.kirinuki.vision.VisualFeaturesReader;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Component
public class CandidateScorer {

    private static final double MAX_OVERLAP = 0.5;
    private static final Logger log = LoggerFactory.getLogger(CandidateScorer.class);

    private final KirinukiPipelineProperties properties;
    private final ObjectMapper objectMapper;
    private final CandidateScoreClient scoreClient;
    private final CandidateFeatureExtractor featureExtractor;
    private final VisualFeaturesReader visualFeaturesReader;

    public CandidateScorer(KirinukiPipelineProperties properties, ObjectMapper objectMapper,
            CandidateScoreClient scoreClient, CandidateFeatureExtractor featureExtractor,
            VisualFeaturesReader visualFeaturesReader) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.scoreClient = scoreClient;
        this.featureExtractor = featureExtractor;
        this.visualFeaturesReader = visualFeaturesReader;
    }

    public void score(Path candidatesFile, Path target, String videoTitle) {
        Path directory = candidatesFile.toAbsolutePath().getParent();
        score(candidatesFile, directory.resolve(Artifacts.VISUAL_FEATURES),
                directory.resolve(Artifacts.AUDIO_FEATURES), directory.resolve(Artifacts.SPEAKER_SEGMENTS),
                directory.resolve(Artifacts.SCENES), target, videoTitle);
    }

    public void score(Path candidatesFile, Path visualFeaturesFile, Path audioFeaturesFile,
            Path speakerSegmentsFile, Path scenesFile, Path target, String videoTitle) {
        List<Candidate> candidates = readCandidates(candidatesFile);
        VisualFeatures visual = visualFeaturesReader.read(visualFeaturesFile);
        FaceTracks faces = visual.faces();
        ScreenAnalysis screen = visual.screen();
        AudioFeatures audio = readArtifact(audioFeaturesFile, AudioFeatures.class, new AudioFeatures(List.of()),
                "audio features");
        SpeakerSegments speakers = readArtifact(speakerSegmentsFile, SpeakerSegments.class, SpeakerSegments.empty(),
                "speaker segments");
        List<Double> sceneCuts = readScenes(scenesFile);

        List<ScoredCandidate> scored = new ArrayList<>();
        for (int index = 0; index < candidates.size(); index++) {
            log.info("Scoring candidate {}/{}", index + 1, candidates.size());
            Candidate candidate = candidates.get(index);
            CandidateFeatures features = featureExtractor.extract(candidate, faces, screen, audio, speakers, sceneCuts,
                    Files.exists(visualFeaturesFile), Files.exists(audioFeaturesFile), Files.exists(speakerSegmentsFile));
            scoreOne(candidate, features, videoTitle).ifPresent(scored::add);
        }
        if (scored.isEmpty() && !candidates.isEmpty()) {
            throw new KirinukiException("Every candidate failed scoring; the model is likely unavailable");
        }

        List<ScoredCandidate> ranked = rank(scored, videoTitle);
        log.info("Scored {} of {} candidates, kept top {} distinct moments", scored.size(), candidates.size(),
                ranked.size());
        write(ranked, target);
        write(scored.stream()
                .sorted(Comparator.comparingInt(ScoredCandidate::overallScore).reversed())
                .toList(), target.resolveSibling(Artifacts.SCORE_AUDIT));
    }

    private List<ScoredCandidate> rank(List<ScoredCandidate> scored, String videoTitle) {
        List<ScoredCandidate> byScore = scored.stream()
                .filter(candidate -> candidate.overallScore() >= properties.scoring().minScore())
                .sorted(Comparator.comparingInt(ScoredCandidate::overallScore).reversed())
                .toList();

        if (byScore.isEmpty() && !scored.isEmpty()) {
            throw new KirinukiException(
                    "All %d candidates scored below the configured min-score of %d".formatted(scored.size(),
                            properties.scoring().minScore()));
        }

        List<ScoredCandidate> distinct = new ArrayList<>();
        for (ScoredCandidate candidate : byScore) {
            if (distinct.stream().noneMatch(existing -> overlaps(existing, candidate))) {
                distinct.add(candidate);
            }
        }
        List<ScoredCandidate> shortlist = distinct.stream()
                .limit(properties.scoring().topClips() * 2L)
                .toList();
        return rerank(shortlist, videoTitle).stream()
                .limit(properties.scoring().topClips())
                .toList();
    }

    private List<ScoredCandidate> rerank(List<ScoredCandidate> shortlist, String videoTitle) {
        if (shortlist.size() < 2) {
            return shortlist;
        }
        try {
            List<Integer> order = scoreClient.rerank(shortlist, videoTitle);
            HashSet<Integer> expected = new HashSet<>(shortlist.stream().map(item -> item.candidate().id()).toList());
            if (order == null || order.size() != shortlist.size() || !new HashSet<>(order).equals(expected)) {
                log.warn("Comparative ranking returned an invalid candidate order; using weighted scores");
                return shortlist;
            }
            return order.stream()
                    .map(id -> shortlist.stream()
                            .filter(item -> item.candidate().id() == id)
                            .findFirst()
                            .orElseThrow())
                    .toList();
        } catch (RuntimeException exception) {
            log.warn("Comparative ranking failed; using weighted scores: {}", exception.getMessage());
            return shortlist;
        }
    }

    private boolean overlaps(ScoredCandidate first, ScoredCandidate second) {
        double shared = Math.min(first.candidate().end(), second.candidate().end())
                - Math.max(first.candidate().start(), second.candidate().start());
        if (shared <= 0) {
            return false;
        }
        double shorter = Math.min(first.candidate().durationSeconds(), second.candidate().durationSeconds());
        return shared / shorter > MAX_OVERLAP;
    }

    private Optional<ScoredCandidate> scoreOne(Candidate candidate, CandidateFeatures features, String videoTitle) {
        try {
            CandidateScore score = scoreClient.score(candidate, features, videoTitle).clamped();
            return Optional.of(new ScoredCandidate(candidate, score, overallScore(score)));
        } catch (RuntimeException exception) {
            log.warn("Skipping candidate {} — scoring failed: {}", candidate.id(), exception.getMessage());
            return Optional.empty();
        }
    }

    private int overallScore(CandidateScore score) {
        Weights weights = properties.scoring().weights();
        int weighted = weights.hook() * score.hook()
                + weights.educationalValue() * score.educationalValue()
                + weights.emotion() * score.emotion()
                + weights.virality() * score.virality();
        return Math.round(100f * weighted / (10 * weights.total()));
    }

    private List<Candidate> readCandidates(Path candidatesFile) {
        try {
            return objectMapper.readValue(Files.readString(candidatesFile), new TypeReference<List<Candidate>>() {
            });
        } catch (IOException exception) {
            throw new KirinukiException("Could not read candidates " + candidatesFile, exception);
        }
    }

    private <T> T readArtifact(Path source, Class<T> type, T empty, String description) {
        if (!Files.exists(source)) {
            return empty;
        }
        try {
            return objectMapper.readValue(Files.readString(source), type);
        } catch (IOException exception) {
            throw new KirinukiException("Could not read " + description + " " + source, exception);
        }
    }

    private List<Double> readScenes(Path scenesFile) {
        if (!Files.exists(scenesFile)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(Files.readString(scenesFile), new TypeReference<List<Double>>() {
            });
        } catch (IOException exception) {
            throw new KirinukiException("Could not read scenes " + scenesFile, exception);
        }
    }

    private void write(List<ScoredCandidate> scored, Path target) {
        try {
            Files.writeString(target, objectMapper.writeValueAsString(scored));
        } catch (IOException exception) {
            throw new KirinukiException("Could not write scores to " + target, exception);
        }
    }
}
