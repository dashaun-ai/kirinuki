package ai.dashaun.kirinuki.pipeline;

import static ai.dashaun.kirinuki.account.Workspace.LEGACY_WORKSPACE_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.dashaun.kirinuki.AbstractIntegrationTest;
import ai.dashaun.kirinuki.config.KirinukiStorageProperties;
import ai.dashaun.kirinuki.storage.StorageService;
import ai.dashaun.kirinuki.video.Video;

class PipelineRecoveryIntegrationTest extends AbstractIntegrationTest {

    @TempDir
    Path root;

    @Test
    void should_resume_only_videos_in_resumable_states() {
        Video downloading = video(PipelineStatus.DOWNLOADING);
        Video readyToPublish = video(PipelineStatus.READY_TO_PUBLISH);
        video(PipelineStatus.READY_FOR_REVIEW);
        video(PipelineStatus.PUBLISHED);
        List<UUID> attempts = new ArrayList<>();
        PipelineOrchestrator orchestrator = orchestrator(attempts::add);

        recovery(orchestrator).resumeUnfinished();

        assertThat(attempts).containsExactlyInAnyOrder(downloading.getId(), readyToPublish.getId());
    }

    @Test
    void should_continue_recovery_when_one_video_cannot_be_started() {
        Video first = video(PipelineStatus.DOWNLOADING);
        Video second = video(PipelineStatus.AI_ANALYSIS);
        List<UUID> attempts = new ArrayList<>();
        PipelineOrchestrator orchestrator = orchestrator(videoId -> {
            attempts.add(videoId);
            if (videoId.equals(first.getId())) {
                throw new IllegalStateException("cannot start");
            }
        });

        recovery(orchestrator).resumeUnfinished();

        assertThat(attempts).containsExactlyInAnyOrder(first.getId(), second.getId());
    }

    @Test
    void should_reuse_a_committed_artifact_when_recovery_re_drives_the_pipeline() throws Exception {
        Video video = video(PipelineStatus.DOWNLOADING);
        StorageService storage = new StorageService(new KirinukiStorageProperties(root));
        Path source = storage.prepareFor(video.getId().toString(), Artifacts.SOURCE);
        Files.writeString(source, "complete");
        AtomicInteger runs = new AtomicInteger();
        PipelineStage download = new PipelineStage() {
            @Override
            public PipelineStatus status() {
                return PipelineStatus.DOWNLOADING;
            }

            @Override
            public String artifact() {
                return Artifacts.SOURCE;
            }

            @Override
            public void run(Video video) {
                runs.incrementAndGet();
            }
        };
        PipelineOrchestrator orchestrator = new PipelineOrchestrator(videoRepository, storage, List.of(download),
                ObservationRegistry.create(), new SimpleMeterRegistry());

        recovery(orchestrator).resumeUnfinished();

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(
                videoRepository.findById(video.getId())).get().extracting(Video::getStatus)
                .isEqualTo(PipelineStatus.MEDIA_PREPARATION));
        assertThat(runs).hasValue(0);
        assertThat(source).hasContent("complete");
    }

    private PipelineRecovery recovery(PipelineOrchestrator orchestrator) {
        return new PipelineRecovery(videoRepository, orchestrator, new SimpleMeterRegistry());
    }

    private PipelineOrchestrator orchestrator(java.util.function.Consumer<UUID> onStart) {
        StorageService storage = new StorageService(new KirinukiStorageProperties(root));
        return new PipelineOrchestrator(videoRepository, storage, List.of(), ObservationRegistry.create(),
                new SimpleMeterRegistry()) {
            @Override
            public void startAsync(UUID videoId) {
                onStart.accept(videoId);
            }
        };
    }

    private Video video(PipelineStatus status) {
        String id = UUID.randomUUID().toString().substring(0, 11);
        return videoRepository.save(new Video(UUID.randomUUID(), LEGACY_WORKSPACE_ID, id, "https://youtu.be/" + id, "A talk", 840,
                "your_javaguy", status, Instant.now(), null));
    }
}
