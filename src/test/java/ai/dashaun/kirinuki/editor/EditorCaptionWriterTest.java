package ai.dashaun.kirinuki.editor;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;
import ai.dashaun.kirinuki.render.CaptionCue;
import ai.dashaun.kirinuki.render.CaptionStyle;
import ai.dashaun.kirinuki.render.SubtitleWriter;

class EditorCaptionWriterTest {

    @TempDir
    Path directory;

    @Test
    void should_write_custom_caption_text_timing_and_position() throws IOException {
        SubtitleWriter writer = new SubtitleWriter(properties());
        Path target = directory.resolve("custom.ass");
        CaptionStyle style = new CaptionStyle(true, "static", false, 92, 120, 3, "top");

        writer.write(List.of(), 10, 12, target, List.of(new CaptionCue("one", 10.5, 11.5, "Edited caption")), style);

        String ass = Files.readString(target);
        assertThat(ass).contains(",92,").contains(",8,60,60,120,1")
                .contains("Dialogue: 0,0:00:00.50,0:00:01.50,Default,,0,0,0,,Edited caption");
    }

    @Test
    void should_disable_the_caption_track_without_removing_the_ass_header() throws IOException {
        SubtitleWriter writer = new SubtitleWriter(properties());
        Path target = directory.resolve("disabled.ass");
        CaptionStyle style = new CaptionStyle(false, "pop", true, 78, 200, 3, "bottom");

        writer.write(List.of(), 10, 12, target, List.of(new CaptionCue("one", 10, 11, "Hidden")), style);

        String ass = Files.readString(target);
        assertThat(ass).startsWith("[Script Info]").doesNotContain("Dialogue:", "Hidden");
    }

    private KirinukiPipelineProperties properties() {
        return new Binder(new MapConfigurationPropertySource(Map.of()))
                .bindOrCreate("kirinuki.pipeline", KirinukiPipelineProperties.class);
    }
}
