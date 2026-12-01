package ai.dashaun.kirinuki.scoring;

import java.util.List;

import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.candidate.Candidate;
import ai.dashaun.kirinuki.media.AudioFeatures;
import ai.dashaun.kirinuki.media.Silence;
import ai.dashaun.kirinuki.vision.FaceSample;
import ai.dashaun.kirinuki.vision.FaceTracks;
import ai.dashaun.kirinuki.vision.ScreenAnalysis;
import ai.dashaun.kirinuki.vision.ScreenSample;
import ai.dashaun.kirinuki.vision.SpeakerSegments;

@Component
public class CandidateFeatureExtractor {

    private static final double MAX_RELIABLE_SILENCE_RATIO = 0.95;

    public CandidateFeatures extract(Candidate candidate, FaceTracks faces, ScreenAnalysis screen, AudioFeatures audio,
            SpeakerSegments speakers, List<Double> sceneCuts) {
        return extract(candidate, faces, screen, audio, speakers, sceneCuts, true, true, true);
    }

    public CandidateFeatures extract(Candidate candidate, FaceTracks faces, ScreenAnalysis screen, AudioFeatures audio,
            SpeakerSegments speakers, List<Double> sceneCuts, boolean visualAvailable, boolean audioAvailable,
            boolean speakersAvailable) {
        List<FaceSample> samples = faces.tracks().stream()
                .flatMap(track -> track.samples().stream())
                .filter(sample -> inWindow(sample.t(), candidate))
                .toList();
        int faceCount = (int) faces.tracks().stream()
                .filter(track -> track.samples().stream().anyMatch(sample -> inWindow(sample.t(), candidate)))
                .count();
        double motion = samples.stream().mapToDouble(FaceSample::motion).average().orElse(0.0);
        boolean codeOnScreen = screen.samples().stream()
                .filter(sample -> inWindow(sample.t(), candidate))
                .anyMatch(ScreenSample::code);
        int sceneChanges = (int) screen.screenChanges().stream().filter(change -> inWindow(change, candidate)).count()
                + (int) sceneCuts.stream().filter(cut -> inWindow(cut, candidate)).count();
        double silenceRatio = silenceRatio(candidate, audio.silences());
        boolean reliableAudio = audioAvailable
                && (silenceRatio < MAX_RELIABLE_SILENCE_RATIO || candidate.text().isBlank());
        int speakerCount = (int) speakers.segments().stream()
                .filter(segment -> segment.end() >= candidate.start() && segment.start() <= candidate.end())
                .map(segment -> segment.speakerId())
                .distinct()
                .count();
        return new CandidateFeatures(faceCount, motion, codeOnScreen, sceneChanges, silenceRatio, speakerCount,
                visualAvailable, reliableAudio, speakersAvailable);
    }

    private boolean inWindow(double timestamp, Candidate candidate) {
        return timestamp >= candidate.start() && timestamp <= candidate.end();
    }

    private double silenceRatio(Candidate candidate, List<Silence> silences) {
        if (candidate.durationSeconds() <= 0) {
            return 0.0;
        }
        List<Silence> overlapping = silences.stream()
                .map(silence -> new Silence(Math.max(silence.start(), candidate.start()),
                        Math.min(silence.end(), candidate.end())))
                .filter(silence -> silence.end() > silence.start())
                .sorted((first, second) -> Double.compare(first.start(), second.start()))
                .toList();
        double silentSeconds = 0.0;
        double currentStart = 0.0;
        double currentEnd = 0.0;
        for (Silence silence : overlapping) {
            if (currentEnd == 0.0 || silence.start() > currentEnd) {
                silentSeconds += Math.max(0.0, currentEnd - currentStart);
                currentStart = silence.start();
                currentEnd = silence.end();
            } else {
                currentEnd = Math.max(currentEnd, silence.end());
            }
        }
        silentSeconds += Math.max(0.0, currentEnd - currentStart);
        return Math.max(0.0, Math.min(1.0, silentSeconds / candidate.durationSeconds()));
    }
}
