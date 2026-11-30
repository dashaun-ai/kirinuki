package ai.dashaun.kirinuki.render;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import ai.dashaun.kirinuki.candidate.Word;
import ai.dashaun.kirinuki.common.KirinukiException;
import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;

class SubtitleWriterTest {

    private static final List<Word> WORDS = List.of(
            new Word(" Hello", 0.0, 0.5),
            new Word(" world.", 0.5, 1.0),
            new Word(" Next", 5.0, 5.5),
            new Word(" bit", 5.5, 6.0));

    @TempDir
    Path directory;

    @ParameterizedTest
    @ValueSource(strings = {"static", "fade", "pop", "slide", "karaoke"})
    void should_write_valid_ass_for_every_caption_template(String template) throws IOException {
        String subtitles = write(WORDS, 0.0, 6.0, Map.of("kirinuki.pipeline.render.caption-template", template));

        assertThat(subtitles)
                .startsWith("[Script Info]")
                .contains("[V4+ Styles]", "[Events]", "Dialogue: 0,0:00:00.00,0:00:06.00,Default");
    }

    @Test
    void should_default_to_pop_captions() {
        assertThat(properties(Map.of()).render().captionTemplate()).isEqualTo("pop");
    }

    @Test
    void should_add_fade_animation() throws IOException {
        String subtitles = write(WORDS, 0.0, 6.0, Map.of("kirinuki.pipeline.render.caption-template", "fade"));

        assertThat(subtitles).contains("{\\fad(150,150)}Hello world. Next bit");
    }

    @Test
    void should_add_pop_animation() throws IOException {
        String subtitles = write(WORDS, 0.0, 6.0, Map.of("kirinuki.pipeline.render.caption-template", "pop"));

        assertThat(subtitles).contains(
                "{\\fscx80\\fscy80\\t(0,120,\\fscx110\\fscy110)\\t(120,200,\\fscx100\\fscy100)}Hello world. Next bit");
    }

    @Test
    void should_add_slide_animation() throws IOException {
        String subtitles = write(WORDS, 0.0, 6.0, Map.of("kirinuki.pipeline.render.caption-template", "slide"));

        assertThat(subtitles).contains("{\\move(540,1760,540,1720,0,200)}Hello world. Next bit");
    }

    @Test
    void should_add_karaoke_timing_to_each_word() throws IOException {
        String subtitles = write(WORDS, 0.0, 6.0, Map.of("kirinuki.pipeline.render.caption-template", "karaoke"));

        assertThat(subtitles).contains("{\\k50}Hello{\\k50} world.{\\k50} Next{\\k50} bit");
    }

    @Test
    void should_leave_static_captions_without_animation_tags() throws IOException {
        String subtitles = write(WORDS, 0.0, 6.0, Map.of("kirinuki.pipeline.render.caption-template", "static"));

        assertThat(subtitles)
                .contains(",Hello world. Next bit")
                .doesNotContain("\\fad(", "\\fscx", "\\t(", "\\move(", "{\\k");
    }

    @Test
    void should_write_one_dialogue_line_per_word_group() throws IOException {
        String subtitles = write(WORDS, 0.4, 5.7, Map.of("kirinuki.pipeline.render.words-per-caption", 2));

        assertThat(subtitles.lines().filter(line -> line.startsWith("Dialogue:"))).hasSize(2);
    }

    @Test
    void should_rebase_caption_timings_onto_the_clip_start() throws IOException {
        String subtitles = write(WORDS, 0.4, 5.7, Map.of(
                "kirinuki.pipeline.render.words-per-caption", 2,
                "kirinuki.pipeline.render.caption-template", "static"));

        assertThat(subtitles).contains("Dialogue: 0,0:00:04.60,0:00:05.30,Default,,0,0,0,,Next bit");
    }

    @Test
    void should_clamp_a_caption_that_runs_past_the_clip_end() throws IOException {
        String subtitles = write(WORDS, 0.0, 5.7, Map.of(
                "kirinuki.pipeline.render.words-per-caption", 4,
                "kirinuki.pipeline.render.caption-template", "static"));

        assertThat(subtitles).contains("Dialogue: 0,0:00:00.00,0:00:05.70,Default,,0,0,0,,Hello world. Next bit");
    }

    @Test
    void should_drop_words_that_fall_outside_the_clip_window() throws IOException {
        String subtitles = write(WORDS, 4.9, 6.1, Map.of(
                "kirinuki.pipeline.render.words-per-caption", 4,
                "kirinuki.pipeline.render.caption-template", "static"));

        assertThat(subtitles).contains(",Next bit").doesNotContain("Hello");
    }

    @Test
    void should_keep_a_word_that_only_partly_overlaps_the_clip_window() throws IOException {
        String subtitles = write(WORDS, 0.7, 6.1, Map.of("kirinuki.pipeline.render.words-per-caption", 1));

        assertThat(subtitles).contains(",world.");
    }

    @Test
    void should_uppercase_captions_when_configured() throws IOException {
        String subtitles = write(WORDS, 0.0, 6.0, Map.of(
                "kirinuki.pipeline.render.words-per-caption", 2,
                "kirinuki.pipeline.render.subtitle-uppercase", true));

        assertThat(subtitles).contains(",HELLO WORLD.");
    }

    @Test
    void should_flatten_a_newline_inside_a_caption_to_a_space() throws IOException {
        String subtitles = write(List.of(new Word(" two\nlines", 0.0, 1.0)), 0.0, 1.0, Map.of());

        assertThat(subtitles).contains(",two lines");
    }

    @Test
    void should_not_add_backslashes_before_commas() throws IOException {
        String subtitles = write(List.of(
                new Word(" Hello,", 0.0, 0.5),
                new Word(" world.", 0.5, 1.0)), 0.0, 1.0, Map.of());

        assertThat(subtitles).contains(",Hello, world.").doesNotContain("\\,");
    }

    @Test
    void should_carry_the_render_size_and_subtitle_style_into_the_header() throws IOException {
        String subtitles = write(WORDS, 0.0, 6.0, Map.of(
                "kirinuki.pipeline.render.width", 1080,
                "kirinuki.pipeline.render.height", 1920,
                "kirinuki.pipeline.render.subtitle-font", "Impact",
                "kirinuki.pipeline.render.subtitle-size", 64,
                "kirinuki.pipeline.render.subtitle-margin-bottom", 150));

        assertThat(subtitles)
                .contains("PlayResX: 1080")
                .contains("PlayResY: 1920")
                .contains("Style: Default,Impact,64,")
                .contains(",1,2,60,60,150,1");
    }

    @Test
    void should_write_custom_caption_colors_weight_and_background() throws IOException {
        SubtitleWriter writer = new SubtitleWriter(properties(Map.of()));
        Path target = directory.resolve("styled.ass");
        CaptionAppearance appearance = new CaptionAppearance("Brand Sans", null, 500, "#112233", "#FF0000",
                "#000000", 3.5, 1.5, "#000000", .75);
        CaptionStyle style = new CaptionStyle(true, "static", false, 78, 200, 3, "bottom", appearance);

        writer.write(WORDS, 0, 6, target, null, style);

        assertThat(Files.readString(target)).contains("Style: Default,Brand Sans,78,&H00332211,&H000000FF")
                .contains(",0,3.5,1.5,3,2,60,60,200,1");
    }

    @Test
    void should_supply_an_uploaded_font_directory_to_ffmpeg() throws IOException {
        SubtitleWriter writer = new SubtitleWriter(properties(Map.of()));
        Path font = directory.resolve("brand.ttf");
        Files.writeString(font, "font");
        CaptionAppearance appearance = new CaptionAppearance("Brand Sans", font.toString(), 700, "#FFFFFF",
                "#FFFF00", "#000000", 4.0, 2.0, "#000000", 0.0);
        CaptionStyle style = new CaptionStyle(true, "static", false, 78, 200, 3, "bottom", appearance);

        assertThat(writer.filter(directory.resolve("captions.ass"), style))
                .contains(":fontsdir=" + directory.toAbsolutePath());
    }

    @Test
    void should_format_timestamps_with_hours_when_the_clip_is_long() throws IOException {
        String subtitles = write(List.of(new Word(" late", 3661.5, 3662.0)), 0.0, 4000.0, Map.of());

        assertThat(subtitles).contains("Dialogue: 0,1:01:01.50,1:01:02.00,");
    }

    @Test
    void should_carry_a_rounded_up_hundredth_into_the_next_second() throws IOException {
        String subtitles = write(List.of(new Word(" tick", 59.999, 60.5)), 0.0, 70.0, Map.of());

        assertThat(subtitles).contains("Dialogue: 0,0:01:00.00,0:01:00.50,");
    }

    @Test
    void should_fail_when_the_subtitle_file_cannot_be_written() {
        SubtitleWriter subtitleWriter = new SubtitleWriter(properties(Map.of()));

        assertThatExceptionOfType(KirinukiException.class)
                .isThrownBy(() -> subtitleWriter.write(WORDS, 0.0, 6.0, directory.resolve("absent/subtitles.ass")))
                .withMessageContaining("Could not write subtitles");
    }

    private String write(List<Word> words, double clipStart, double clipEnd, Map<String, Object> configuration)
            throws IOException {
        Map<String, Object> settings = new java.util.HashMap<>(configuration);
        settings.putIfAbsent("kirinuki.pipeline.render.words-per-caption", 4);
        settings.putIfAbsent("kirinuki.pipeline.render.caption-template", "static");
        Path target = directory.resolve("subtitles.ass");
        new SubtitleWriter(properties(settings)).write(words, clipStart, clipEnd, target);
        return Files.readString(target);
    }

    private KirinukiPipelineProperties properties(Map<String, Object> configuration) {
        return new Binder(new MapConfigurationPropertySource(configuration))
                .bindOrCreate("kirinuki.pipeline", KirinukiPipelineProperties.class);
    }
}
