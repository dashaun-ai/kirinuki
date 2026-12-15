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
import ai.dashaun.kirinuki.vision.SpeakerDiarizer;
import ai.dashaun.kirinuki.vision.SpeakerSegments;
import tools.jackson.databind.json.JsonMapper;

class SpeakerDiarizationStageTest {

    @TempDir
    Path tempDir;

    private final JsonMapper objectMapper = new JsonMapper();

    @Test
    void should_write_speaker_segments_artifact() throws Exception {
        String videoId = UUID.randomUUID().toString();
        StorageService storageService = new StorageService(new KirinukiStorageProperties(tempDir));
        SpeakerDiarizationStage stage = new SpeakerDiarizationStage(storageService, new SpeakerDiarizer(),
                new TranscriptReader(objectMapper),
                new ai.dashaun.kirinuki.vision.VisualFeaturesReader(objectMapper), objectMapper);
        writeFaces(storageService, videoId);
        writeTranscript(storageService, videoId);

        stage.run(new Video(UUID.fromString(videoId), LEGACY_WORKSPACE_ID, "abc123", "https://example.com", "Test", 8, null,
                PipelineStatus.FEATURE_EXTRACTION, Instant.now(), null));
        storageService.commit(videoId, Artifacts.SPEAKER_SEGMENTS);

        Path target = storageService.resolve(videoId, Artifacts.SPEAKER_SEGMENTS);
        assertThat(target).exists();
        SpeakerSegments segments = objectMapper.readValue(Files.readString(target), SpeakerSegments.class);
        assertThat(segments.segments()).hasSize(1);
        assertThat(segments.segments().getFirst().speakerId()).isZero();
        assertThat(stage.artifact()).isEqualTo(Artifacts.SPEAKER_SEGMENTS);
        assertThat(stage.status()).isEqualTo(PipelineStatus.SCENE_ANALYSIS);
    }

    private void writeFaces(StorageService storageService, String videoId) throws Exception {
        Path target = storageService.temporaryFor(videoId, Artifacts.FACES);
        Files.writeString(target, objectMapper.writeValueAsString(new FaceTracks(1920, 1080, List.of(
                new FaceTrack(1, List.of(new FaceSample(1.25, 960, 540, 200, 200, 0.5)))))));
        storageService.commit(videoId, Artifacts.FACES);
    }

    private void writeTranscript(StorageService storageService, String videoId) throws Exception {
        Path target = storageService.temporaryFor(videoId, Artifacts.TRANSCRIPT);
        Files.writeString(target, """
                {"segments":[{"words":[
                {"word":"hello","start":1.0,"end":1.5}
                ]}]}""");
        storageService.commit(videoId, Artifacts.TRANSCRIPT);
    }
}
