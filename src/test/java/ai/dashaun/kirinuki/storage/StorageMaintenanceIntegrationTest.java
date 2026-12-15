package ai.dashaun.kirinuki.storage;

import static ai.dashaun.kirinuki.account.Workspace.LEGACY_WORKSPACE_ID;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.util.unit.DataSize;

import ai.dashaun.kirinuki.AbstractIntegrationTest;
import ai.dashaun.kirinuki.config.KirinukiStorageProperties;
import ai.dashaun.kirinuki.editor.ClipProject;
import ai.dashaun.kirinuki.editor.ProjectRenderStatus;
import ai.dashaun.kirinuki.pipeline.PipelineOrchestrator;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.storage.StorageMaintenance.CleanupSummary;
import ai.dashaun.kirinuki.video.Video;

class StorageMaintenanceIntegrationTest extends AbstractIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-12T09:00:00Z");

    @TempDir
    Path root;

    @Test
    void should_delete_only_expired_temporary_entries_for_a_known_video() throws Exception {
        Video video = video(PipelineStatus.READY_FOR_REVIEW);
        Path directory = root.resolve(video.getId().toString());
        Path expired = write(directory.resolve("audio.part.wav"), "expired");
        Path fresh = write(directory.resolve("source.part.mp4"), "fresh");
        Path source = write(directory.resolve("source.mp4"), "source");
        Path segments = directory.resolve("designed.mp4.segments");
        write(segments.resolve("shot-000.mp4"), "segment");
        age(expired, Duration.ofDays(2));
        ageTree(segments, Duration.ofDays(2));
        age(source, Duration.ofDays(30));

        CleanupSummary summary = maintenance().cleanupExpired();

        assertThat(expired).doesNotExist();
        assertThat(segments).doesNotExist();
        assertThat(fresh).exists();
        assertThat(source).exists();
        assertThat(summary.bytesReclaimed()).isPositive();
    }

    @Test
    void should_delete_expired_orphan_uuid_directories_and_ignore_other_directories() throws Exception {
        Path orphan = root.resolve(UUID.randomUUID().toString());
        write(orphan.resolve("source.mp4"), "orphan");
        Path unrelated = root.resolve("scratch");
        Path unrelatedFile = write(unrelated.resolve("keep.txt"), "keep");
        ageTree(orphan, Duration.ofDays(8));
        ageTree(unrelated, Duration.ofDays(8));

        maintenance().cleanupExpired();

        assertThat(orphan).doesNotExist();
        assertThat(unrelatedFile).exists();
    }

    @Test
    void should_leave_temporary_files_alone_while_an_editor_render_is_active() throws Exception {
        Video video = video(PipelineStatus.READY_FOR_REVIEW);
        Instant now = Instant.now();
        clipProjectRepository.save(new ClipProject(UUID.randomUUID(), video.getId(), 1, "{}", 1,
                ProjectRenderStatus.RENDERING, null, null, 1L, now, now));
        Path temporary = write(root.resolve(video.getId().toString()).resolve("editor/clip-1/render-1.part.mp4"),
                "partial");
        age(temporary, Duration.ofDays(2));

        maintenance().cleanupExpired();

        assertThat(temporary).exists();
    }

    private StorageMaintenance maintenance() {
        KirinukiStorageProperties properties = new KirinukiStorageProperties(root, DataSize.ofGigabytes(2),
                DataSize.ofGigabytes(1), Duration.ofHours(1), Duration.ofMinutes(1), Duration.ofHours(24),
                Duration.ofDays(7), true);
        StorageService storage = new StorageService(properties);
        PipelineOrchestrator orchestrator = new PipelineOrchestrator(videoRepository, storage, List.of(),
                ObservationRegistry.create(), new SimpleMeterRegistry());
        return new StorageMaintenance(properties, videoRepository, orchestrator, clipProjectRepository,
                designedEditRepository, Clock.fixed(NOW, ZoneOffset.UTC), new SimpleMeterRegistry());
    }

    private Video video(PipelineStatus status) {
        String id = UUID.randomUUID().toString().substring(0, 11);
        return videoRepository.save(new Video(UUID.randomUUID(), LEGACY_WORKSPACE_ID, id, "https://youtu.be/" + id, "A talk", 840,
                "your_javaguy", status, Instant.now(), null));
    }

    private Path write(Path path, String content) throws Exception {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content);
        return path;
    }

    private void age(Path path, Duration age) throws Exception {
        Files.setLastModifiedTime(path, FileTime.from(NOW.minus(age)));
    }

    private void ageTree(Path root, Duration age) throws Exception {
        try (var walk = Files.walk(root)) {
            for (Path path : walk.toList()) {
                age(path, age);
            }
        }
    }
}
