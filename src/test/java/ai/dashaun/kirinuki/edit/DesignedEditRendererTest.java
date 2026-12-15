package ai.dashaun.kirinuki.edit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.dashaun.kirinuki.candidate.Candidate;
import ai.dashaun.kirinuki.candidate.TranscriptReader;
import ai.dashaun.kirinuki.common.ProcessRunner;
import ai.dashaun.kirinuki.common.ToolNotAvailableException;
import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;
import ai.dashaun.kirinuki.config.KirinukiPipelineProperties.Edit.Renderer;
import ai.dashaun.kirinuki.render.CaptionAppearance;
import ai.dashaun.kirinuki.render.CaptionStyle;
import ai.dashaun.kirinuki.render.FramingStyle;
import ai.dashaun.kirinuki.render.SubtitleWriter;
import ai.dashaun.kirinuki.scoring.CandidateScore;
import ai.dashaun.kirinuki.scoring.ScoredCandidate;
import tools.jackson.databind.json.JsonMapper;

class DesignedEditRendererTest {

    @TempDir
    Path directory;

    private Path source;
    private Path transcript;
    private DesignedEditRenderer renderer;

    @BeforeEach
    void setUp() throws IOException {
        KirinukiPipelineProperties properties = new KirinukiPipelineProperties(
                new KirinukiPipelineProperties.Media("ffmpeg", java.time.Duration.ofMinutes(5)),
                null, null, null, null,
                new KirinukiPipelineProperties.Render("blur-fill", 1080, 1920, 1.0, 28, "ultrafast", 3, "Arial", 78,
                        false, 200, "pop", java.time.Duration.ofMillis(400), java.time.Duration.ofMillis(600),
                        java.time.Duration.ofMillis(1200), 30, java.time.Duration.ofMinutes(5),
                        new KirinukiPipelineProperties.Render.Reframe(3.0, 1.25, 480, 480, 8, 0.05),
                        new KirinukiPipelineProperties.Render.JumpCuts(false, 0.3, 0.5, 0.15)),
                null, null, null, null,
                new KirinukiPipelineProperties.Edit(true, true, 3, "spring", "llama4:latest", 0.4, 2048, 0.8, 6, 12,
                        0.6, null, null, null, null, null, null,
                        new KirinukiPipelineProperties.Edit.BRoll(directory.resolve("broll").toString(),
                                Duration.ofDays(30), 50), Renderer.HYBRID, true, Duration.ofMinutes(30)),
                null, null);
        JsonMapper objectMapper = new JsonMapper();
        SubtitleWriter subtitleWriter = new SubtitleWriter(properties);
        ProcessRunner processRunner = new ProcessRunner(io.micrometer.observation.ObservationRegistry.create());
        FrameComposer frameComposer = new FrameComposer(subtitleWriter);
        SourceLayout sourceLayout = new SourceLayout(properties, processRunner, subtitleWriter, frameComposer);
        KineticRenderer kineticRenderer = new KineticRenderer(processRunner, properties);
        renderer = new DesignedEditRenderer(properties, processRunner, new TranscriptReader(objectMapper),
                subtitleWriter, List.of(sourceLayout), kineticRenderer, objectMapper,
                new EditMixer(processRunner, properties), new BRollLibrary(properties),
                new BRollRenderer(processRunner, subtitleWriter), frameComposer);
        source = directory.resolve("source.mp4");
        transcript = directory.resolve("transcript.json");
        createSourceVideo();
        createTranscript();
    }

    private void createTranscript() throws IOException {
        Files.writeString(transcript, """
                {"segments":[{"words":[
                {"word":"hello","start":0.0,"end":0.5},
                {"word":"world","start":0.5,"end":1.0},
                {"word":"this","start":1.0,"end":1.5},
                {"word":"is","start":1.5,"end":2.0},
                {"word":"a","start":2.0,"end":2.5},
                {"word":"test","start":2.5,"end":3.0},
                {"word":"clip","start":3.0,"end":3.5},
                {"word":"thanks","start":3.5,"end":4.0}
                ]}]}""");
    }

    private void createSourceVideo() {
        try {
            new ProcessRunner(io.micrometer.observation.ObservationRegistry.create()).run("ffmpeg", List.of("ffmpeg",
                    "-y",
                    "-f", "lavfi",
                    "-i", "testsrc=duration=10:size=1920x1080:rate=30",
                    "-f", "lavfi",
                    "-i", "sine=frequency=1000:duration=10",
                    "-c:v", "libx264",
                    "-preset", "ultrafast",
                    "-crf", "28",
                    "-c:a", "aac",
                    "-pix_fmt", "yuv420p",
                    source.toString()), java.time.Duration.ofMinutes(1));
        } catch (ToolNotAvailableException exception) {
            source = null;
        }
    }

    @Test
    void should_render_designed_edit_from_plan() throws IOException {
        assumeTrue(source != null && Files.exists(source), "ffmpeg not available");
        ScoredCandidate scored = new ScoredCandidate(new Candidate(1, 0.0, 5.0, 0, 0, "hello world"),
                new CandidateScore(8, 8, 8, 8, List.of(), "reason"), 80);
        EditPlan plan = new EditPlan(1, "#6DB33F", List.of(
                new Shot(0, 2, ShotBlock.SOURCE, null, null, null, null, null, 1.04, null, ShotType.SPEAKER, null, null,
                        null, null),
                new Shot(2, 4, ShotBlock.SLAM, "SLAM", null, null, null, null, null, null, ShotType.SPEAKER, null, null,
                        null, null),
                new Shot(4, 5, ShotBlock.OUTRO, "Thanks", null, null, null, null, null, null, ShotType.SPEAKER, null,
                        null, null, null)), List.of());
        Path output = directory.resolve("designed").resolve("designed.mp4");

        renderer.render(source, transcript, scored, plan, "Test Title", output);

        assertThat(output).exists();
        assertThat(Files.size(output)).isGreaterThan(0);
    }

    @Test
    void should_render_image_shot_from_local_broll_library() throws IOException {
        assumeTrue(source != null && Files.exists(source), "ffmpeg not available");
        Path broll = directory.resolve("broll");
        Files.createDirectories(broll);
        Path asset = broll.resolve("city-skyline.png");
        new ProcessRunner(io.micrometer.observation.ObservationRegistry.create()).run("ffmpeg", List.of("ffmpeg",
                "-y",
                "-f", "lavfi",
                "-i", "testsrc=size=640x360:rate=1",
                "-frames:v", "1",
                asset.toString()), Duration.ofMinutes(1));
        ScoredCandidate scored = new ScoredCandidate(new Candidate(1, 0.0, 2.0, 0, 0, "hello world"),
                new CandidateScore(8, 8, 8, 8, List.of(), "reason"), 80);
        Shot shot = new Shot(0, 2, ShotBlock.IMAGE, null, null, null, null, "city skyline", null, null, null, null,
                null, null, null);
        EditPlan plan = new EditPlan(1, "spring", List.of(shot), List.of());
        Path output = directory.resolve("designed").resolve("broll.mp4");

        renderer.render(source, transcript, scored, plan, "Test Title", output);

        assertThat(output).exists();
        assertThat(Files.size(output)).isGreaterThan(0);
    }

    @Test
    void should_render_captions_with_a_custom_font_file() throws IOException {
        Path font = Path.of("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf");
        assumeTrue(source != null && Files.exists(source) && Files.isRegularFile(font),
                "ffmpeg or test font not available");
        CaptionAppearance appearance = new CaptionAppearance("DejaVu Sans", font.toString(), 700, "#FFFFFF",
                "#6DB33F", "#000000", 4.0, 2.0, "#000000", 0.0);
        CaptionStyle captions = new CaptionStyle(true, "pop", false, 78, 200, 3, "bottom", appearance);
        Shot shot = new Shot(0, 1, ShotBlock.SOURCE, null, null, null, null, null, 1.0, null, ShotType.SPEAKER,
                null, null, null, null).withCaptions(null, captions)
                .withFraming(new FramingStyle("blur-fill", "solid", "#101210", "#253321", null, 1.0, .5, 18));
        ScoredCandidate scored = new ScoredCandidate(new Candidate(1, 0.0, 1.0, 0, 0, "hello world"),
                new CandidateScore(8, 8, 8, 8, List.of(), "reason"), 80);
        Path output = directory.resolve("designed").resolve("custom-font.mp4");

        renderer.render(source, transcript, scored, new EditPlan(1, "spring", List.of(shot), List.of()), "Test Title",
                output);

        assertThat(output).exists();
        assertThat(Files.size(output)).isGreaterThan(0);
    }

    @Test
    void should_render_every_landscape_framing_mode() throws IOException {
        assumeTrue(source != null && Files.exists(source), "ffmpeg not available");
        Path background = directory.resolve("background.png");
        new ProcessRunner(io.micrometer.observation.ObservationRegistry.create()).run("ffmpeg", List.of("ffmpeg", "-y", "-f", "lavfi", "-i",
                "color=c=0x6DB33F:size=640x360", "-frames:v", "1", background.toString()), Duration.ofMinutes(1));
        List<FramingStyle> styles = List.of(
                new FramingStyle("auto", "solid", "#101210", "#253321", null, 1.0, .5, 18),
                new FramingStyle("smart-crop", "solid", "#101210", "#253321", null, 1.0, .5, 18),
                new FramingStyle("blur-fill", "solid", "#101210", "#253321", null, 1.0, .5, 18),
                new FramingStyle("brand", "gradient", "#101210", "#253321", null, .9, .45, 18),
                new FramingStyle("split", "solid", "#101210", "#253321", null, 1.0, .5, 18),
                new FramingStyle("fit", "solid", "#101210", "#253321", null, 1.0, .5, 18),
                new FramingStyle("manual", "solid", "#101210", "#253321", null, 1.0, .5, 18),
                new FramingStyle("brand", "image", "#101210", "#253321", background.toString(), 1.0, .5, 18));
        ScoredCandidate scored = new ScoredCandidate(new Candidate(1, 0.0, 1.0, 0, 0, "hello world"),
                new CandidateScore(8, 8, 8, 8, List.of(), "reason"), 80);

        for (int index = 0; index < styles.size(); index++) {
            Shot shot = new Shot(0, 1, ShotBlock.SOURCE, null, null, null, null, null, 1.0, null, ShotType.SPEAKER,
                    null, null, null, null).withFraming(styles.get(index));
            if (styles.get(index).mode().equals("manual")) {
                shot = shot.withFocus(new Region(.1, .1, .8, .8));
            }
            Path output = directory.resolve("designed").resolve("framing-" + index + ".mp4");
            renderer.render(source, transcript, scored, new EditPlan(1, "spring", List.of(shot), List.of()),
                    "Test Title", output);
            assertThat(output).exists();
            assertThat(Files.size(output)).isGreaterThan(0);
        }
    }
}
