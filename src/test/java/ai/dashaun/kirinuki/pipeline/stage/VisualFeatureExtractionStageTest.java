package ai.dashaun.kirinuki.pipeline.stage;

import static ai.dashaun.kirinuki.account.Workspace.LEGACY_WORKSPACE_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.dashaun.kirinuki.config.KirinukiStorageProperties;
import ai.dashaun.kirinuki.pipeline.Artifacts;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.storage.StorageService;
import ai.dashaun.kirinuki.video.Video;
import ai.dashaun.kirinuki.vision.VisualFeatureExtractor;

class VisualFeatureExtractionStageTest {

    @TempDir
    Path directory;

    @Test
    void should_extract_visual_features_as_a_feature_fan_out_member() throws Exception {
        StorageService storageService = new StorageService(new KirinukiStorageProperties(directory));
        VisualFeatureExtractor extractor = mock(VisualFeatureExtractor.class);
        VisualFeatureExtractionStage stage = new VisualFeatureExtractionStage(storageService, extractor);
        String videoId = UUID.randomUUID().toString();
        Path source = storageService.prepareFor(videoId, Artifacts.SOURCE);
        Files.createFile(source);
        Video video = new Video(UUID.fromString(videoId), LEGACY_WORKSPACE_ID, "abc123", "https://example.com", "Test", 8, null,
                PipelineStatus.FEATURE_EXTRACTION, Instant.now(), null);

        stage.run(video);

        verify(extractor).extract(source, storageService.resolve(videoId, "visual-features.part.json"));
        assertThat(stage.artifact()).isEqualTo(Artifacts.VISUAL_FEATURES);
        assertThat(stage.status()).isEqualTo(PipelineStatus.FEATURE_EXTRACTION);
    }
}
