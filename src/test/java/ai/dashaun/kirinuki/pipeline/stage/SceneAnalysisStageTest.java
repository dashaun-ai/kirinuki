package ai.dashaun.kirinuki.pipeline.stage;

import static ai.dashaun.kirinuki.account.Workspace.LEGACY_WORKSPACE_ID;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.dashaun.kirinuki.candidate.TranscriptReader;
import ai.dashaun.kirinuki.config.KirinukiStorageProperties;
import ai.dashaun.kirinuki.pipeline.Artifacts;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.storage.StorageService;
import ai.dashaun.kirinuki.video.Video;
import ai.dashaun.kirinuki.vision.FaceSample;
import ai.dashaun.kirinuki.vision.FaceTrack;
import ai.dashaun.kirinuki.vision.FaceTracks;
import ai.dashaun.kirinuki.vision.Scene;
import ai.dashaun.kirinuki.vision.ScreenAnalysis;
import ai.dashaun.kirinuki.vision.ScreenRegion;
import ai.dashaun.kirinuki.vision.ScreenSample;
import ai.dashaun.kirinuki.vision.SpeakerTracker;
import ai.dashaun.kirinuki.vision.VisualFeatures;
import ai.dashaun.kirinuki.vision.VisualFeaturesReader;
import tools.jackson.databind.json.JsonMapper;

class SceneAnalysisStageTest {

    @TempDir
    Path tempDir;

    private final JsonMapper objectMapper = new JsonMapper();

    @Test
    void should_combine_visual_features_and_transcript_into_scene_json() throws Exception {
        String videoId = UUID.randomUUID().toString();
        StorageService storageService = new StorageService(new KirinukiStorageProperties(tempDir));
        SpeakerTracker speakerTracker = new SpeakerTracker(properties());
        TranscriptReader transcriptReader = new TranscriptReader(objectMapper);
        SceneAnalysisStage stage = new SceneAnalysisStage(storageService, speakerTracker, transcriptReader,
                new VisualFeaturesReader(objectMapper), objectMapper);

        writeVisualFeatures(storageService, videoId);
        writeTranscript(storageService, videoId);

        stage.run(new Video(UUID.fromString(videoId), LEGACY_WORKSPACE_ID, "abc123", "https://example.com", "Test", 8, null,
                PipelineStatus.SCENE_ANALYSIS, Instant.now(), null));
        storageService.commit(videoId, Artifacts.SCENE);

        Path sceneFile = storageService.resolve(videoId, Artifacts.SCENE);
        assertThat(sceneFile).exists();
        Scene scene = objectMapper.readValue(Files.readString(sceneFile), Scene.class);
        assertThat(scene.hasCode()).isTrue();
        assertThat(scene.screenRegion()).isNotNull();
        assertThat(scene.activeSpeaker()).hasSize(1);
    }

    private void writeVisualFeatures(StorageService storageService, String videoId) throws Exception {
        ScreenRegion region = new ScreenRegion(0.1, 0.1, 0.8, 0.8);
        ScreenAnalysis screen = new ScreenAnalysis(region, List.of(2.0), true,
                List.of(new ScreenSample(0.0, region, true)));
        FaceTracks faces = new FaceTracks(1920, 1080, List.of(
                new FaceTrack(1, List.of(new FaceSample(1.0, 960, 540, 200, 200, 2.0),
                        new FaceSample(5.0, 960, 540, 200, 200, 1.0)))));
        Path target = storageService.temporaryFor(videoId, Artifacts.VISUAL_FEATURES);
        Files.writeString(target, objectMapper.writeValueAsString(new VisualFeatures(faces, screen)));
        storageService.commit(videoId, Artifacts.VISUAL_FEATURES);
    }

    private void writeTranscript(StorageService storageService, String videoId) throws Exception {
        Path target = storageService.temporaryFor(videoId, Artifacts.TRANSCRIPT);
        Files.writeString(target, """
                {"segments":[{"words":[
                {"word":"hello","start":1.0,"end":1.5},
                {"word":"world","start":1.5,"end":2.0}
                ]}]}""");
        storageService.commit(videoId, Artifacts.TRANSCRIPT);
    }

    private ai.dashaun.kirinuki.config.KirinukiPipelineProperties properties() {
        return new org.springframework.boot.context.properties.bind.Binder(
                new org.springframework.boot.context.properties.source.MapConfigurationPropertySource(
                        java.util.Map.of()))
                .bindOrCreate("kirinuki.pipeline",
                        ai.dashaun.kirinuki.config.KirinukiPipelineProperties.class);
    }
}
