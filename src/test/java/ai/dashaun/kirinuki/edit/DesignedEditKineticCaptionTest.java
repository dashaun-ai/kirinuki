package ai.dashaun.kirinuki.edit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import ai.dashaun.kirinuki.candidate.Candidate;
import ai.dashaun.kirinuki.candidate.TranscriptReader;
import ai.dashaun.kirinuki.common.ProcessRunner;
import ai.dashaun.kirinuki.common.ToolNotAvailableException;
import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;
import ai.dashaun.kirinuki.render.CaptionCue;
import ai.dashaun.kirinuki.render.CaptionStyle;
import ai.dashaun.kirinuki.render.SubtitleWriter;
import ai.dashaun.kirinuki.scoring.CandidateScore;
import ai.dashaun.kirinuki.scoring.ScoredCandidate;
import tools.jackson.databind.json.JsonMapper;

class DesignedEditKineticCaptionTest {

    @TempDir
    Path directory;

    private final ProcessRunner processRunner = spy(new ProcessRunner(io.micrometer.observation.ObservationRegistry.create()));
    private Path source;
    private Path transcript;
    private DesignedEditRenderer renderer;
    private KineticRenderer kineticRenderer;

    @BeforeEach
    void setUp() throws IOException {
        KirinukiPipelineProperties properties = new Binder(new MapConfigurationPropertySource(Map.of(
                "kirinuki.pipeline.media.timeout", "1m",
                "kirinuki.pipeline.render.width", 270,
                "kirinuki.pipeline.render.height", 480,
                "kirinuki.pipeline.render.preset", "ultrafast",
                "kirinuki.pipeline.render.crf", 28)))
                        .bindOrCreate("kirinuki.pipeline", KirinukiPipelineProperties.class);
        JsonMapper objectMapper = new JsonMapper();
        kineticRenderer = mock(KineticRenderer.class);
        SubtitleWriter subtitleWriter = new SubtitleWriter(properties);
        renderer = new DesignedEditRenderer(properties, processRunner, new TranscriptReader(objectMapper),
                subtitleWriter, List.of(), kineticRenderer, objectMapper,
                new EditMixer(processRunner, properties), mock(BRollLibrary.class), mock(BRollRenderer.class),
                new FrameComposer(subtitleWriter));
        source = directory.resolve("source.mp4");
        transcript = directory.resolve("transcript.json");
        Files.writeString(transcript, """
                {"segments":[{"words":[{"word":"hello","start":0.0,"end":1.0}]}]}
                """);
        createSource();
    }

    @Test
    void should_burn_custom_captions_into_kinetic_visuals() throws Exception {
        assumeTrue(source != null && Files.exists(source), "ffmpeg not available");
        doAnswer(invocation -> {
            Path output = invocation.getArgument(2);
            processRunner.run("ffmpeg", List.of("ffmpeg", "-y", "-hide_banner", "-nostats",
                    "-f", "lavfi", "-i", "color=c=navy:size=270x480:rate=30:duration=1",
                    "-f", "lavfi", "-i", "sine=frequency=440:duration=1",
                    "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p",
                    "-c:a", "aac", output.toString()), Duration.ofMinutes(1));
            return null;
        }).when(kineticRenderer).render(any(), any(), any());
        Shot shot = new Shot(0, 1, ShotBlock.HIGHLIGHT, null, null, null, null, null, null, null,
                ShotType.KINETIC, null, null, new KineticSpec("timeline", "Java versions", List.of()), null)
                .withCaptions(List.of(new CaptionCue("cue", 0, 1, "Kinetic caption")),
                        new CaptionStyle(true, "static", false, 48, 40, 3, "bottom"));
        ScoredCandidate scored = new ScoredCandidate(new Candidate(1, 0, 1, 0, 1, "hello"),
                new CandidateScore(8, 8, 8, 8, List.of(), "reason"), 80);
        Path output = directory.resolve("kinetic").resolve("kinetic.mp4");

        renderer.render(source, transcript, scored, new EditPlan(1, "spring", List.of(shot), List.of()),
                "Java", output);

        assertThat(output).isRegularFile();
        assertThat(probeDuration(output)).isBetween(0.8, 1.2);
        ArgumentCaptor<List<String>> commands = ArgumentCaptor.forClass(List.class);
        verify(processRunner, atLeastOnce()).run(anyString(), commands.capture(), any(Duration.class));
        assertThat(commands.getAllValues())
                .anyMatch(command -> command.stream().anyMatch(part -> part.startsWith("subtitles=")));
        verify(kineticRenderer).render(any(), any(), any());
    }

    private void createSource() {
        try {
            processRunner.run("ffmpeg", List.of("ffmpeg", "-y", "-hide_banner", "-nostats",
                    "-f", "lavfi", "-i", "testsrc=duration=1:size=320x180:rate=30",
                    "-f", "lavfi", "-i", "sine=frequency=1000:duration=1",
                    "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p",
                    "-c:a", "aac", source.toString()), Duration.ofMinutes(1));
        } catch (ToolNotAvailableException exception) {
            source = null;
        }
    }

    private double probeDuration(Path path) {
        String output = processRunner.run("ffprobe", List.of("ffprobe", "-v", "error", "-show_entries",
                "format=duration", "-of", "csv=p=0", path.toString()), Duration.ofMinutes(1));
        return Double.parseDouble(output.strip());
    }
}
