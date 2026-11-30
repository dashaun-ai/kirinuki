package ai.dashaun.kirinuki.editor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class EditorRenderRecovery {

    private static final Logger log = LoggerFactory.getLogger(EditorRenderRecovery.class);

    private final ClipProjectRepository projectRepository;
    private final EditorExportService exportService;

    public EditorRenderRecovery(ClipProjectRepository projectRepository, EditorExportService exportService) {
        this.projectRepository = projectRepository;
        this.exportService = exportService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recoverInterruptedRenders() {
        List<ClipProject> interrupted = projectRepository.findByStatusIn(
                List.of(ProjectRenderStatus.QUEUED, ProjectRenderStatus.RENDERING));
        for (ClipProject project : interrupted) {
            long activeRevision = project.getActiveRenderRevision() == null
                    ? project.getRevision()
                    : project.getActiveRenderRevision();
            boolean current = project.getRevision() == activeRevision;
            project.setStatus(current ? ProjectRenderStatus.FAILED : ProjectRenderStatus.DRAFT);
            project.setLastError(current
                    ? "Render was interrupted by an application restart; start the render again"
                    : null);
            project.setActiveRenderRevision(null);
            project.setUpdatedAt(Instant.now());
            projectRepository.save(project);
            discardTemporary(project.getVideoId(), project.getClipIndex(), activeRevision);
        }
        if (!interrupted.isEmpty()) {
            log.info("Marked {} interrupted editor render(s) as retryable", interrupted.size());
        }
    }

    private void discardTemporary(UUID videoId, int clipIndex, long revision) {
        Path temporary = exportService.temporaryPath(videoId, clipIndex, revision);
        delete(temporary);
        delete(temporary.resolveSibling(temporary.getFileName().toString() + ".segments"));
    }

    private void delete(Path path) {
        if (!Files.exists(path)) {
            return;
        }
        try {
            if (!Files.isDirectory(path)) {
                Files.deleteIfExists(path);
                return;
            }
            try (var walk = Files.walk(path)) {
                walk.sorted(Comparator.reverseOrder()).forEach(item -> {
                    try {
                        Files.deleteIfExists(item);
                    } catch (IOException exception) {
                        log.warn("Could not delete interrupted render artifact {}", item, exception);
                    }
                });
            }
        } catch (IOException exception) {
            log.warn("Could not clean interrupted render artifact {}", path, exception);
        }
    }
}
