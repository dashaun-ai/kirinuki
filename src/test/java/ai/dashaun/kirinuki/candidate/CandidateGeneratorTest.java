package ai.dashaun.kirinuki.candidate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;
import ai.dashaun.kirinuki.media.AudioFeatures;
import ai.dashaun.kirinuki.media.Silence;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class CandidateGeneratorTest {

    private final ObjectMapper objectMapper = new JsonMapper();

    @TempDir
    Path directory;

    @Test
    void should_emit_short_and_long_windows_starting_at_each_valid_segment() throws IOException {
        List<Candidate> candidates = generate(sentences(10), List.of(), Map.of(
                "kirinuki.pipeline.candidates.min-duration", "2s",
                "kirinuki.pipeline.candidates.max-duration", "5s"));

        assertThat(candidates).hasSize(17);
        assertThat(candidates.subList(0, 2))
                .extracting(Candidate::start, Candidate::end)
                .containsExactly(tuple(0.0, 2.0), tuple(0.0, 5.0));
        assertThat(candidates).extracting(Candidate::start).contains(1.0, 8.0);
    }

    @Test
    void should_number_candidates_sequentially_from_zero() throws IOException {
        List<Candidate> candidates = generate(sentences(10), List.of(), Map.of(
                "kirinuki.pipeline.candidates.min-duration", "2s",
                "kirinuki.pipeline.candidates.max-duration", "5s"));

        assertThat(candidates).extracting(Candidate::id)
                .containsExactly(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16);
    }

    @Test
    void should_carry_the_word_range_of_the_window_onto_the_candidate() throws IOException {
        List<Candidate> candidates = generate(sentences(10), List.of(), Map.of(
                "kirinuki.pipeline.candidates.min-duration", "2s",
                "kirinuki.pipeline.candidates.max-duration", "5s"));

        assertThat(candidates.getFirst().firstWordIndex()).isZero();
        assertThat(candidates.getFirst().lastWordIndex()).isEqualTo(1);
    }

    @Test
    void should_emit_only_the_short_window_when_the_group_cannot_be_extended() throws IOException {
        List<Candidate> candidates = generate(sentences(4), List.of(), Map.of(
                "kirinuki.pipeline.candidates.min-duration", "2s",
                "kirinuki.pipeline.candidates.max-duration", "2s"));

        assertThat(candidates)
                .extracting(Candidate::start, Candidate::end)
                .containsExactly(tuple(0.0, 2.0), tuple(1.0, 3.0), tuple(2.0, 4.0));
    }

    @Test
    void should_keep_the_whole_transcript_together_when_nothing_marks_a_boundary() throws IOException {
        List<Candidate> candidates = generate(unpunctuated(4), List.of(), Map.of(
                "kirinuki.pipeline.candidates.min-duration", "1s",
                "kirinuki.pipeline.candidates.max-duration", "2s"));

        assertThat(candidates).extracting(Candidate::text).containsExactly("a b c d");
    }

    @Test
    void should_split_unpunctuated_speech_on_a_silence() throws IOException {
        List<Candidate> candidates = generate(unpunctuated(4), List.of(new Silence(2.0, 2.4)), Map.of(
                "kirinuki.pipeline.candidates.min-duration", "1s",
                "kirinuki.pipeline.candidates.max-duration", "2s"));

        assertThat(candidates).extracting(Candidate::text).containsExactly("a b", "c d");
    }

    @Test
    void should_ignore_a_silence_that_contains_transcribed_speech() throws IOException {
        List<Candidate> candidates = generate(unpunctuated(4), List.of(new Silence(0.0, 4.0)), Map.of(
                "kirinuki.pipeline.candidates.min-duration", "1s",
                "kirinuki.pipeline.candidates.max-duration", "2s"));

        assertThat(candidates).extracting(Candidate::text).containsExactly("a b c d");
    }

    @Test
    void should_not_cut_a_punctuated_sentence_at_an_internal_pause() throws IOException {
        List<Word> words = List.of(
                new Word(" We", 0, 1), new Word(" need", 1, 2), new Word(" more", 2, 3),
                new Word(" context.", 3, 4), new Word(" Next", 4, 5), new Word(" idea.", 5, 6));

        List<Candidate> candidates = generate(words, List.of(new Silence(1.9, 2.2)), Map.of(
                "kirinuki.pipeline.candidates.min-duration", "2s",
                "kirinuki.pipeline.candidates.max-duration", "5s"));

        assertThat(candidates).extracting(Candidate::text)
                .containsExactly("We need more context.", "Next idea.");
    }

    @Test
    void should_extend_beyond_the_preferred_maximum_to_finish_a_sentence() throws IOException {
        List<Word> words = List.of(
                new Word(" This", 0, 1), new Word(" sentence", 1, 2), new Word(" needs", 2, 3),
                new Word(" its", 3, 4), new Word(" complete", 4, 5), new Word(" thought.", 5, 6));

        List<Candidate> candidates = generate(words, List.of(new Silence(2.9, 3.1)), Map.of(
                "kirinuki.pipeline.candidates.min-duration", "1s",
                "kirinuki.pipeline.candidates.max-duration", "3s"));

        assertThat(candidates).extracting(Candidate::text).containsExactly("This sentence needs its complete thought.");
        assertThat(candidates.getFirst().end()).isEqualTo(6.0);
    }

    @Test
    void should_join_segment_texts_with_a_single_space_inside_a_window() throws IOException {
        List<Candidate> candidates = generate(sentences(4), List.of(), Map.of(
                "kirinuki.pipeline.candidates.min-duration", "2s",
                "kirinuki.pipeline.candidates.max-duration", "2s"));

        assertThat(candidates.getFirst().text()).isEqualTo("w0. w1.");
    }

    @Test
    void should_choose_the_best_local_group_from_each_timeline_bucket() throws IOException {
        List<Candidate> candidates = generate(sentences(20), List.of(), Map.of(
                "kirinuki.pipeline.candidates.min-duration", "2s",
                "kirinuki.pipeline.candidates.max-duration", "5s",
                "kirinuki.pipeline.candidates.max-candidates", 4));

        assertThat(candidates).extracting(Candidate::start).containsExactly(0.0, 0.0, 9.0, 9.0);
    }

    @Test
    void should_prefer_a_clear_question_over_a_filler_opening_in_the_same_bucket() throws IOException {
        List<Word> words = sentences(20);
        words.set(0, new Word(" and.", 0, 1));
        words.set(1, new Word(" Why?", 1, 2));

        List<Candidate> candidates = generate(words, List.of(), Map.of(
                "kirinuki.pipeline.candidates.min-duration", "2s",
                "kirinuki.pipeline.candidates.max-duration", "5s",
                "kirinuki.pipeline.candidates.max-candidates", 4));

        assertThat(candidates).extracting(Candidate::start).containsExactly(1.0, 1.0, 9.0, 9.0);
    }

    @Test
    void should_keep_every_group_when_they_fit_inside_the_candidate_limit() throws IOException {
        List<Candidate> candidates = generate(sentences(10), List.of(), Map.of(
                "kirinuki.pipeline.candidates.min-duration", "2s",
                "kirinuki.pipeline.candidates.max-duration", "5s",
                "kirinuki.pipeline.candidates.max-candidates", 40));

        assertThat(candidates).hasSize(17);
    }

    @Test
    void should_ignore_a_missing_audio_feature_file() throws IOException {
        Path transcript = writeTranscript(sentences(10));
        CandidateGenerator generator = generator(Map.of(
                "kirinuki.pipeline.candidates.min-duration", "2s",
                "kirinuki.pipeline.candidates.max-duration", "5s"));
        Path target = directory.resolve("candidates.json");

        generator.generate(transcript, directory.resolve("absent-audio.json"), target);

        assertThat(readCandidates(target)).hasSize(17);
    }

    private List<Candidate> generate(List<Word> words, List<Silence> silences, Map<String, Object> configuration)
            throws IOException {
        Path target = directory.resolve("candidates.json");
        generator(configuration).generate(writeTranscript(words), writeAudio(silences), target);
        return readCandidates(target);
    }

    private CandidateGenerator generator(Map<String, Object> configuration) {
        return new CandidateGenerator(properties(configuration), objectMapper, new TranscriptReader(objectMapper));
    }

    private List<Word> sentences(int count) {
        List<Word> words = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            words.add(new Word(" w%d.".formatted(index), index, index + 1));
        }
        return words;
    }

    private List<Word> unpunctuated(int count) {
        List<Word> words = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            words.add(new Word(" %s".formatted((char) ('a' + index)), index, index + 1));
        }
        return words;
    }

    private Path writeTranscript(List<Word> words) throws IOException {
        List<Map<String, Object>> serialised = words.stream()
                .map(word -> Map.<String, Object>of("word", word.text(), "start", word.start(), "end", word.end()))
                .toList();
        String json = objectMapper.writeValueAsString(Map.of("segments", List.of(Map.of("words", serialised))));
        return Files.writeString(directory.resolve("transcript.json"), json);
    }

    private Path writeAudio(List<Silence> silences) throws IOException {
        return Files.writeString(directory.resolve("audio-features.json"),
                objectMapper.writeValueAsString(new AudioFeatures(silences)));
    }

    private List<Candidate> readCandidates(Path target) throws IOException {
        return objectMapper.readValue(Files.readString(target), new TypeReference<List<Candidate>>() {
        });
    }

    private KirinukiPipelineProperties properties(Map<String, Object> configuration) {
        return new Binder(new MapConfigurationPropertySource(configuration))
                .bindOrCreate("kirinuki.pipeline", KirinukiPipelineProperties.class);
    }
}
