package ai.dashaun.kirinuki.vision;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import ai.dashaun.kirinuki.candidate.Word;

class SpeakerDiarizerTest {

    private final SpeakerDiarizer diarizer = new SpeakerDiarizer();

    @Test
    void should_return_empty_when_tracks_or_words_are_empty() {
        List<FaceTrack> tracks = List.of(track(1, 300, 5.0, 0.25, 1.25));
        List<Word> words = List.of(new Word("hello", 0.0, 0.5));

        assertThat(diarizer.diarize(List.of(), words).segments()).isEmpty();
        assertThat(diarizer.diarize(tracks, List.of()).segments()).isEmpty();
    }

    @Test
    void should_produce_one_segment_for_a_continuous_single_speaker_run() {
        List<FaceTrack> tracks = List.of(track(1, 300, 0.5, 0.25, 0.75, 1.25));
        List<Word> words = List.of(
                new Word("hello", 0.0, 0.5),
                new Word("there", 0.5, 1.0),
                new Word("world", 1.0, 1.5));

        SpeakerSegments result = diarizer.diarize(tracks, words);

        assertThat(result.segments()).containsExactly(new SpeakerSegment(0.0, 1.5, 0, 0.5));
    }

    @Test
    void should_assign_two_speaker_ids_when_speakers_alternate() {
        List<FaceTrack> tracks = List.of(
                new FaceTrack(1, List.of(
                        new FaceSample(0.25, 300, 500, 200, 180, 5.0),
                        new FaceSample(1.25, 300, 500, 200, 180, 1.0),
                        new FaceSample(2.25, 300, 500, 200, 180, 5.0))),
                new FaceTrack(2, List.of(
                        new FaceSample(0.25, 1500, 500, 200, 180, 1.0),
                        new FaceSample(1.25, 1500, 500, 200, 180, 5.0),
                        new FaceSample(2.25, 1500, 500, 200, 180, 1.0))));
        List<Word> words = List.of(
                new Word("hello", 0.0, 0.5),
                new Word("there", 1.0, 1.5),
                new Word("again", 2.0, 2.5));

        SpeakerSegments result = diarizer.diarize(tracks, words);

        assertThat(result.segments()).extracting(SpeakerSegment::speakerId).containsExactly(0, 1, 0);
        assertThat(result.segments()).extracting(SpeakerSegment::speakerId).containsOnly(0, 1);
    }

    @Test
    void should_merge_consecutive_same_speaker_words() {
        List<FaceTrack> tracks = List.of(track(1, 300, 2.0, 0.25, 0.75, 1.25));
        List<Word> words = List.of(
                new Word("one", 0.0, 0.5),
                new Word("two", 0.5, 1.0),
                new Word("three", 1.0, 1.5));

        SpeakerSegments result = diarizer.diarize(tracks, words);

        assertThat(result.segments()).hasSize(1);
        assertThat(result.segments().getFirst())
                .isEqualTo(new SpeakerSegment(0.0, 1.5, 0, 1.0));
    }

    private FaceTrack track(int id, double cx, double motion, double... times) {
        List<FaceSample> samples = java.util.Arrays.stream(times)
                .mapToObj(time -> new FaceSample(time, cx, 500, 200, 180, motion))
                .toList();
        return new FaceTrack(id, samples);
    }
}
