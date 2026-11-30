package ai.dashaun.kirinuki.editor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import ai.dashaun.kirinuki.config.KirinukiStorageProperties;
import ai.dashaun.kirinuki.storage.StorageService;

@ExtendWith(MockitoExtension.class)
class EditorRenderRecoveryTest {

    @Mock
    private ClipProjectRepository projectRepository;

    @TempDir
    Path directory;

    private EditorExportService exportService;
    private EditorRenderRecovery recovery;

    @BeforeEach
    void setUp() {
        StorageService storageService = new StorageService(new KirinukiStorageProperties(directory));
        exportService = new EditorExportService(projectRepository, storageService);
        recovery = new EditorRenderRecovery(projectRepository, exportService);
    }

    @Test
    void should_mark_interrupted_render_retryable_and_preserve_previous_export() throws Exception {
        UUID videoId = UUID.randomUUID();
        ClipProject project = project(videoId, 3, ProjectRenderStatus.RENDERING, 2L, 3L);
        when(projectRepository.findByStatusIn(List.of(ProjectRenderStatus.QUEUED, ProjectRenderStatus.RENDERING)))
                .thenReturn(List.of(project));
        Path previous = exportService.path(videoId, 1, 2);
        Files.createDirectories(previous.getParent());
        Files.writeString(previous, "complete");
        Path partial = exportService.temporaryPath(videoId, 1, 3);
        Files.writeString(partial, "partial");
        Path segment = partial.resolveSibling(partial.getFileName().toString() + ".segments").resolve("shot-000.mp4");
        Files.createDirectories(segment.getParent());
        Files.writeString(segment, "partial segment");

        recovery.recoverInterruptedRenders();

        assertThat(project.getStatus()).isEqualTo(ProjectRenderStatus.FAILED);
        assertThat(project.getLastError()).contains("application restart");
        assertThat(project.getActiveRenderRevision()).isNull();
        assertThat(previous).hasContent("complete");
        assertThat(partial).doesNotExist();
        assertThat(segment.getParent()).doesNotExist();
        verify(projectRepository).save(project);
    }

    @Test
    void should_leave_newer_unrendered_edits_as_draft_after_recovering_an_old_render() {
        UUID videoId = UUID.randomUUID();
        ClipProject project = project(videoId, 4, ProjectRenderStatus.QUEUED, 2L, 3L);
        when(projectRepository.findByStatusIn(List.of(ProjectRenderStatus.QUEUED, ProjectRenderStatus.RENDERING)))
                .thenReturn(List.of(project));

        recovery.recoverInterruptedRenders();

        assertThat(project.getStatus()).isEqualTo(ProjectRenderStatus.DRAFT);
        assertThat(project.getLastError()).isNull();
        assertThat(project.getRenderedRevision()).isEqualTo(2L);
        assertThat(project.getActiveRenderRevision()).isNull();
    }

    private ClipProject project(UUID videoId, long revision, ProjectRenderStatus status, Long renderedRevision,
            Long activeRenderRevision) {
        Instant now = Instant.now();
        return new ClipProject(UUID.randomUUID(), videoId, 1, "{}", revision, status, null, renderedRevision,
                activeRenderRevision, now, now);
    }
}
