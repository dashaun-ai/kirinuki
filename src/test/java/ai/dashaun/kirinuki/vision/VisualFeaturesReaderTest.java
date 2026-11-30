package ai.dashaun.kirinuki.vision;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.dashaun.kirinuki.pipeline.Artifacts;
import tools.jackson.databind.json.JsonMapper;

class VisualFeaturesReaderTest {

    @TempDir
    Path directory;

    private final JsonMapper objectMapper = new JsonMapper();
    private final VisualFeaturesReader reader = new VisualFeaturesReader(objectMapper);

    @Test
    void should_read_unified_visual_features() throws Exception {
        ScreenRegion region = new ScreenRegion(0.0, 0.0, 1.0, 1.0);
        ScreenAnalysis screen = new ScreenAnalysis(region, List.of(3.0), true,
                List.of(new ScreenSample(2.0, region, true)));
        VisualFeatures expected = new VisualFeatures(FaceTracks.empty(), screen);
        Path source = directory.resolve(Artifacts.VISUAL_FEATURES);
        Files.writeString(source, objectMapper.writeValueAsString(expected));

        VisualFeatures actual = reader.read(source);

        assertThat(actual).isEqualTo(expected);
        assertThat(actual.screen().samples().getFirst().screenShare()).isTrue();
        assertThat(actual.transitions()).containsExactly(3.0);
    }

    @Test
    void should_read_legacy_face_and_screen_artifacts() throws Exception {
        FaceTracks faces = new FaceTracks(1920, 1080, List.of(
                new FaceTrack(1, List.of(new FaceSample(1.0, 100, 100, 50, 60, 0.5)))));
        Files.writeString(directory.resolve(Artifacts.FACES), objectMapper.writeValueAsString(faces));
        Files.writeString(directory.resolve(Artifacts.SCREEN_ANALYSIS),
                "{\"screenRegion\":{\"x\":0.1,\"y\":0.1,\"w\":0.8,\"h\":0.8},"
                        + "\"screenChanges\":[4.0],\"hasCode\":true}");

        VisualFeatures actual = reader.read(directory.resolve(Artifacts.VISUAL_FEATURES));

        assertThat(actual.faces()).isEqualTo(faces);
        assertThat(actual.screen().hasCode()).isTrue();
        assertThat(actual.screen().samples()).isEmpty();
        assertThat(actual.transitions()).containsExactly(4.0);
    }

    @Test
    void should_return_empty_features_when_no_visual_artifacts_exist() {
        VisualFeatures actual = reader.read(directory.resolve(Artifacts.VISUAL_FEATURES));

        assertThat(actual).isEqualTo(VisualFeatures.empty());
    }
}
