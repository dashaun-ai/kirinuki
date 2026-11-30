package ai.dashaun.kirinuki.vision;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import tools.jackson.databind.json.JsonMapper;

class VisualFeatureExtractorTest {

    @TempDir
    Path directory;

    @Test
    void should_combine_face_screen_and_transition_features() throws Exception {
        FaceExtractor faceExtractor = mock(FaceExtractor.class);
        ScreenAnalyzer screenAnalyzer = mock(ScreenAnalyzer.class);
        JsonMapper objectMapper = new JsonMapper();
        VisualFeatureExtractor extractor = new VisualFeatureExtractor(faceExtractor, screenAnalyzer, objectMapper);
        Path source = Files.createFile(directory.resolve("source.mp4"));
        Path target = directory.resolve("visual-features.json");
        FaceTracks faces = new FaceTracks(1280, 720, List.of(
                new FaceTrack(1, List.of(new FaceSample(1.0, 320, 240, 120, 140, 2.0)))));
        ScreenRegion region = new ScreenRegion(0.1, 0.1, 0.8, 0.7);
        ScreenAnalysis screen = new ScreenAnalysis(region, List.of(2.0, 4.0), true,
                List.of(new ScreenSample(0.0, region, true), new ScreenSample(2.0, region, true)));
        doAnswer(invocation -> {
            Files.writeString(invocation.getArgument(1), objectMapper.writeValueAsString(faces));
            return null;
        }).when(faceExtractor).extract(eq(source), any());
        doAnswer(invocation -> {
            Files.writeString(invocation.getArgument(1), objectMapper.writeValueAsString(screen));
            return null;
        }).when(screenAnalyzer).analyze(eq(source), any());

        extractor.extract(source, target);

        VisualFeatures features = objectMapper.readValue(Files.readString(target), VisualFeatures.class);
        assertThat(features.faces()).isEqualTo(faces);
        assertThat(features.screen()).isEqualTo(screen);
        assertThat(features.transitions()).containsExactly(2.0, 4.0);
        assertThat(features.screen().samples()).allMatch(ScreenSample::screenShare);
    }
}
