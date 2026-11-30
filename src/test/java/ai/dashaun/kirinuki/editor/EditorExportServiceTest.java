package ai.dashaun.kirinuki.editor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import ai.dashaun.kirinuki.common.KirinukiException;
import ai.dashaun.kirinuki.config.KirinukiStorageProperties;
import ai.dashaun.kirinuki.storage.StorageService;

@ExtendWith(MockitoExtension.class)
class EditorExportServiceTest {

    private static final UUID VIDEO_ID = UUID.randomUUID();

    @Mock
    private ClipProjectRepository projectRepository;

    @TempDir
    Path directory;

    private StorageService storageService;
    private EditorExportService exportService;

    @BeforeEach
    void setUp() {
        storageService = new StorageService(new KirinukiStorageProperties(directory));
        exportService = new EditorExportService(projectRepository, storageService);
    }

    @Test
    void should_use_original_clip_when_no_editor_project_exists() {
        when(projectRepository.findByVideoIdAndClipIndex(VIDEO_ID, 1)).thenReturn(Optional.empty());

        assertThat(exportService.currentForPublish(VIDEO_ID, 1)).isEmpty();
    }

    @Test
    void should_use_original_clip_when_editor_was_opened_without_changes() {
        when(projectRepository.findByVideoIdAndClipIndex(VIDEO_ID, 1))
                .thenReturn(Optional.of(project(1, ProjectRenderStatus.DRAFT, null, null)));

        assertThat(exportService.currentForPublish(VIDEO_ID, 1)).isEmpty();
    }

    @Test
    void should_select_the_current_successful_editor_export() throws Exception {
        Path output = storageService.prepareFor(VIDEO_ID.toString(), "editor/clip-1/render-3.mp4");
        Files.writeString(output, "video");
        when(projectRepository.findByVideoIdAndClipIndex(VIDEO_ID, 1))
                .thenReturn(Optional.of(project(3, ProjectRenderStatus.READY, 3L, null)));

        assertThat(exportService.currentForPublish(VIDEO_ID, 1)).contains(output);
    }

    @Test
    void should_reject_publishing_unrendered_changes_over_an_older_export() {
        when(projectRepository.findByVideoIdAndClipIndex(VIDEO_ID, 1))
                .thenReturn(Optional.of(project(3, ProjectRenderStatus.DRAFT, 2L, null)));

        assertThatThrownBy(() -> exportService.currentForPublish(VIDEO_ID, 1))
                .isInstanceOf(KirinukiException.class)
                .hasMessageContaining("unrendered editor changes");
    }

    @Test
    void should_reject_publishing_while_the_current_export_is_rendering() {
        when(projectRepository.findByVideoIdAndClipIndex(VIDEO_ID, 1))
                .thenReturn(Optional.of(project(3, ProjectRenderStatus.RENDERING, 2L, 3L)));

        assertThatThrownBy(() -> exportService.currentForPublish(VIDEO_ID, 1))
                .isInstanceOf(KirinukiException.class)
                .hasMessageContaining("is rendering");
    }

    @Test
    void should_reject_a_ready_project_whose_export_is_missing() {
        when(projectRepository.findByVideoIdAndClipIndex(VIDEO_ID, 1))
                .thenReturn(Optional.of(project(3, ProjectRenderStatus.READY, 3L, null)));

        assertThatThrownBy(() -> exportService.currentForPublish(VIDEO_ID, 1))
                .isInstanceOf(KirinukiException.class)
                .hasMessageContaining("export is missing");
    }

    private ClipProject project(long revision, ProjectRenderStatus status, Long renderedRevision,
            Long activeRenderRevision) {
        Instant now = Instant.now();
        return new ClipProject(UUID.randomUUID(), VIDEO_ID, 1, "{}", revision, status, null, renderedRevision,
                activeRenderRevision, now, now);
    }
}
