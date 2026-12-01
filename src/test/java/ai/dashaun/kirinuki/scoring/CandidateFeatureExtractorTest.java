package ai.dashaun.kirinuki.scoring;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import ai.dashaun.kirinuki.candidate.Candidate;
import ai.dashaun.kirinuki.media.AudioFeatures;
import ai.dashaun.kirinuki.media.Silence;
import ai.dashaun.kirinuki.vision.FaceSample;
import ai.dashaun.kirinuki.vision.FaceTrack;
import ai.dashaun.kirinuki.vision.FaceTracks;
import ai.dashaun.kirinuki.vision.ScreenAnalysis;
import ai.dashaun.kirinuki.vision.ScreenSample;
import ai.dashaun.kirinuki.vision.SpeakerSegment;
import ai.dashaun.kirinuki.vision.SpeakerSegments;

class CandidateFeatureExtractorTest {

    private final CandidateFeatureExtractor extractor = new CandidateFeatureExtractor();

    @Test
    void should_compute_features_for_the_candidate_window() {
        Candidate candidate = candidate(10.0, 20.0);
        FaceTracks faces = new FaceTracks(1920, 1080, List.of(
                new FaceTrack(1, List.of(sample(9.0, 0.9), sample(12.0, 0.2), sample(16.0, 0.4))),
                new FaceTrack(2, List.of(sample(14.0, 0.6))),
                new FaceTrack(3, List.of(sample(21.0, 0.8)))));
        ScreenAnalysis screen = new ScreenAnalysis(null, List.of(9.0, 11.0, 18.0, 21.0), true,
                List.of(new ScreenSample(9.0, null, true, true), new ScreenSample(12.0, null, true, true)));
        AudioFeatures audio = new AudioFeatures(List.of(
                new Silence(8.0, 11.0), new Silence(14.0, 16.0), new Silence(19.0, 22.0)));
        SpeakerSegments speakers = new SpeakerSegments(List.of(
                new SpeakerSegment(8.0, 12.0, 4, 0.9),
                new SpeakerSegment(12.0, 18.0, 4, 0.9),
                new SpeakerSegment(15.0, 19.0, 7, 0.8),
                new SpeakerSegment(20.0, 22.0, 9, 0.7)));

        CandidateFeatures features = extractor.extract(candidate, faces, screen, audio, speakers,
                List.of(10.0, 13.0, 20.0, 25.0));

        assertThat(features.faceCount()).isEqualTo(2);
        assertThat(features.motion()).isCloseTo(0.4, org.assertj.core.data.Offset.offset(0.000001));
        assertThat(features.codeOnScreen()).isTrue();
        assertThat(features.sceneChanges()).isEqualTo(5);
        assertThat(features.silenceRatio()).isEqualTo(0.4);
        assertThat(features.speakerCount()).isEqualTo(3);
        assertThat(features.visualAvailable()).isTrue();
        assertThat(features.audioAvailable()).isTrue();
        assertThat(features.speakersAvailable()).isTrue();
    }

    @Test
    void should_return_empty_features_for_unavailable_inputs() {
        CandidateFeatures features = extractor.extract(candidate(10.0, 20.0), FaceTracks.empty(),
                ScreenAnalysis.empty(), new AudioFeatures(List.of()), SpeakerSegments.empty(), List.of(),
                false, false, false);

        assertThat(features).isEqualTo(CandidateFeatures.empty());
    }

    @Test
    void should_not_double_count_overlapping_silences() {
        CandidateFeatures features = extractor.extract(candidate(10.0, 20.0), FaceTracks.empty(),
                ScreenAnalysis.empty(), new AudioFeatures(List.of(new Silence(10.0, 16.0), new Silence(12.0, 20.0))),
                SpeakerSegments.empty(), List.of());

        assertThat(features.silenceRatio()).isEqualTo(1.0);
    }

    @Test
    void should_mark_silence_unreliable_when_it_covers_a_transcribed_candidate() {
        CandidateFeatures features = extractor.extract(candidate(10.0, 20.0), FaceTracks.empty(),
                ScreenAnalysis.empty(), new AudioFeatures(List.of(new Silence(0.0, 30.0))),
                SpeakerSegments.empty(), List.of());

        assertThat(features.silenceRatio()).isEqualTo(1.0);
        assertThat(features.audioAvailable()).isFalse();
    }

    @Test
    void should_not_use_code_detected_outside_the_candidate_window() {
        ScreenAnalysis screen = new ScreenAnalysis(null, List.of(), true,
                List.of(new ScreenSample(9.0, null, true, true), new ScreenSample(12.0, null, true, false)));

        CandidateFeatures features = extractor.extract(candidate(10.0, 20.0), FaceTracks.empty(), screen,
                new AudioFeatures(List.of()), SpeakerSegments.empty(), List.of());

        assertThat(features.codeOnScreen()).isFalse();
    }

    private Candidate candidate(double start, double end) {
        return new Candidate(1, start, end, 0, 10, "candidate");
    }

    private FaceSample sample(double timestamp, double motion) {
        return new FaceSample(timestamp, 100.0, 100.0, 50.0, 50.0, motion);
    }
}
