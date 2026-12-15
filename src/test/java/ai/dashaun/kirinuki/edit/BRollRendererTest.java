package ai.dashaun.kirinuki.edit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import ai.dashaun.kirinuki.common.ProcessRunner;
import ai.dashaun.kirinuki.common.ToolNotAvailableException;
import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;
import ai.dashaun.kirinuki.render.CaptionCue;
import ai.dashaun.kirinuki.render.CaptionStyle;
import ai.dashaun.kirinuki.render.SubtitleWriter;

class BRollRendererTest {

    @TempDir
    Path directory;

    private final ProcessRunner processRunner = new ProcessRunner(io.micrometer.observation.ObservationRegistry.create());
    private Path image;
    private KirinukiPipelineProperties properties;

    @BeforeEach
    void setUp() {
        properties = new Binder(new MapConfigurationPropertySource(Map.of(
                "kirinuki.pipeline.media.timeout", "1m",
                "kirinuki.pipeline.render.width", 270,
                "kirinuki.pipeline.render.height", 480,
                "kirinuki.pipeline.render.preset", "ultrafast",
                "kirinuki.pipeline.render.crf", 28)))
                        .bindOrCreate("kirinuki.pipeline", KirinukiPipelineProperties.class);
        image = directory.resolve("city.png");
        try {
            processRunner.run("ffmpeg", List.of("ffmpeg",
                    "-y",
                    "-f", "lavfi",
                    "-i", "testsrc=size=640x360:rate=1",
                    "-frames:v", "1",
                    image.toString()), Duration.ofMinutes(1));
        } catch (ToolNotAvailableException exception) {
            image = null;
        }
    }

    @Test
    void should_render_image_asset_with_custom_captions() throws Exception {
        assumeTrue(image != null && Files.exists(image), "ffmpeg not available");
        Shot shot = new Shot(0, 1, ShotBlock.IMAGE, null, null, null, null, "city", null, null, null, null, null,
                null, null).withCaptions(List.of(new CaptionCue("cue", 0, 1, "B-roll caption")),
                        new CaptionStyle(true, "static", false, 48, 40, 3, "bottom"));
        Path output = directory.resolve("broll.mp4");

        Path result = new BRollRenderer(processRunner, new SubtitleWriter(properties))
                .render(shot, image, List.of(), 0.0, 1.0, output, properties);

        assertThat(result).isEqualTo(output);
        assertThat(output).exists();
        assertThat(Files.size(output)).isGreaterThan(0);
        assertThat(videoDimensions(output)).isEqualTo("270,480");
        assertThat(duration(output)).isBetween(0.8, 1.3);
        assertThat(Files.readString(output.resolveSibling(output.getFileName() + ".ass"))).contains("B-roll caption");
    }

    @Test
    void should_loop_video_asset_to_expected_duration() throws Exception {
        assumeTrue(image != null && Files.exists(image), "ffmpeg not available");
        Path asset = directory.resolve("city.mp4");
        processRunner.run("ffmpeg", List.of("ffmpeg",
                "-y",
                "-f", "lavfi",
                "-i", "testsrc=duration=0.25:size=640x360:rate=30",
                "-c:v", "libx264",
                "-preset", "ultrafast",
                "-pix_fmt", "yuv420p",
                asset.toString()), Duration.ofMinutes(1));
        Shot shot = new Shot(0, 1, ShotBlock.IMAGE, null, null, null, null, "city", null, null, null, null, null,
                null, null);
        Path output = directory.resolve("broll-video.mp4");

        new BRollRenderer(processRunner, new SubtitleWriter(properties))
                .render(shot, asset, List.of(), 0.0, 1.0, output, properties);

        assertThat(output).exists();
        assertThat(videoDimensions(output)).isEqualTo("270,480");
        assertThat(duration(output)).isBetween(0.8, 1.3);
    }

    private String videoDimensions(Path video) {
        return processRunner.run("ffprobe", List.of("ffprobe",
                "-v", "error",
                "-select_streams", "v:0",
                "-show_entries", "stream=width,height",
                "-of", "csv=p=0",
                video.toString()), Duration.ofMinutes(1)).strip();
    }

    private double duration(Path video) {
        String output = processRunner.run("ffprobe", List.of("ffprobe",
                "-v", "error",
                "-show_entries", "format=duration",
                "-of", "csv=p=0",
                video.toString()), Duration.ofMinutes(1));
        return Double.parseDouble(output.strip());
    }
}
