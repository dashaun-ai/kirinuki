package ai.dashaun.kirinuki.editor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.common.KirinukiException;
import ai.dashaun.kirinuki.storage.StorageService;

@Component
public class EditorExportService {

    private final ClipProjectRepository projectRepository;
    private final StorageService storageService;

    public EditorExportService(ClipProjectRepository projectRepository, StorageService storageService) {
        this.projectRepository = projectRepository;
        this.storageService = storageService;
    }

    public Path exportPath(UUID videoId, int clipIndex, Long requestedRevision) {
        ClipProject project = projectRepository.findByVideoIdAndClipIndex(videoId, clipIndex)
                .orElseThrow(() -> new ProjectNotFoundException(videoId, clipIndex));
        Long revision = requestedRevision == null ? project.getRenderedRevision() : requestedRevision;
        if (revision == null) {
            throw new ProjectNotFoundException(videoId, clipIndex);
        }
        Path path = path(videoId, clipIndex, revision);
        if (!Files.isRegularFile(path)) {
            throw new ProjectNotFoundException(videoId, clipIndex);
        }
        return path;
    }

    public Optional<Path> currentForPublish(UUID videoId, int clipIndex) {
        ClipProject project = projectRepository.findByVideoIdAndClipIndex(videoId, clipIndex).orElse(null);
        if (project == null || project.getStatus() == ProjectRenderStatus.DRAFT && project.getRenderedRevision() == null
                && project.getRevision() == 1) {
            return Optional.empty();
        }
        if (project.getStatus() == ProjectRenderStatus.QUEUED
                || project.getStatus() == ProjectRenderStatus.RENDERING) {
            throw new KirinukiException("Clip " + clipIndex + " is rendering; publish after the render completes");
        }
        Long renderedRevision = project.getRenderedRevision();
        if (project.getStatus() != ProjectRenderStatus.READY || renderedRevision == null
                || renderedRevision.longValue() != project.getRevision()) {
            throw new KirinukiException(
                    "Clip " + clipIndex + " has unrendered editor changes; render the current revision before publishing");
        }
        Path path = path(videoId, clipIndex, renderedRevision);
        if (!Files.isRegularFile(path)) {
            throw new KirinukiException("Clip " + clipIndex + " editor export is missing; render it again before publishing");
        }
        return Optional.of(path);
    }

    public Path path(UUID videoId, int clipIndex, long revision) {
        return storageService.resolve(videoId.toString(), "editor/clip-" + clipIndex + "/render-" + revision + ".mp4");
    }

    public Path temporaryPath(UUID videoId, int clipIndex, long revision) {
        Path output = path(videoId, clipIndex, revision);
        return output.resolveSibling(output.getFileName().toString().replace(".mp4", ".part.mp4"));
    }
}
