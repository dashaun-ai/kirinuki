package ai.dashaun.kirinuki.editor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Semaphore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ai.dashaun.kirinuki.common.KirinukiException;
import ai.dashaun.kirinuki.edit.DesignedEditRenderer;
import ai.dashaun.kirinuki.edit.Shot;
import ai.dashaun.kirinuki.edit.ShotBlock;
import ai.dashaun.kirinuki.pipeline.Artifacts;
import ai.dashaun.kirinuki.render.CaptionAppearance;
import ai.dashaun.kirinuki.render.CaptionStyle;
import ai.dashaun.kirinuki.render.FramingStyle;
import ai.dashaun.kirinuki.scoring.ScoredCandidate;
import ai.dashaun.kirinuki.storage.StorageService;
import ai.dashaun.kirinuki.video.Video;
import ai.dashaun.kirinuki.video.VideoRepository;
import ai.dashaun.kirinuki.video.VideoService;
import tools.jackson.databind.ObjectMapper;

@Service
public class EditorProjectService {

    private static final Logger log = LoggerFactory.getLogger(EditorProjectService.class);

    private final Semaphore renders = new Semaphore(1);
    private final ClipProjectRepository projectRepository;
    private final ProjectRevisionRepository revisionRepository;
    private final ProjectFactory projectFactory;
    private final ProjectValidator validator;
    private final DesignedEditRenderer renderer;
    private final StorageService storageService;
    private final ObjectMapper objectMapper;
    private final VideoRepository videoRepository;
    private final VideoService videoService;
    private final EditorAssetService assetService;
    private final EditorExportService exportService;

    public EditorProjectService(ClipProjectRepository projectRepository, ProjectRevisionRepository revisionRepository,
            ProjectFactory projectFactory, ProjectValidator validator, DesignedEditRenderer renderer,
            StorageService storageService, ObjectMapper objectMapper, VideoRepository videoRepository,
            VideoService videoService, EditorAssetService assetService, EditorExportService exportService) {
        this.projectRepository = projectRepository;
        this.revisionRepository = revisionRepository;
        this.projectFactory = projectFactory;
        this.validator = validator;
        this.renderer = renderer;
        this.storageService = storageService;
        this.objectMapper = objectMapper;
        this.videoRepository = videoRepository;
        this.videoService = videoService;
        this.assetService = assetService;
        this.exportService = exportService;
    }

    @Transactional
    public ProjectResponse get(UUID videoId, int clipIndex) {
        videoService.findById(videoId);
        ClipProject project = projectRepository.findByVideoIdAndClipIndex(videoId, clipIndex)
                .orElseGet(() -> create(videoId, clipIndex));
        return response(project);
    }

    @Transactional
    public ProjectResponse save(UUID videoId, int clipIndex, SaveProjectRequest request) {
        ClipProject project = required(videoId, clipIndex);
        ProjectDocument document = request.document();
        validator.validate(document, projectFactory.scored(videoId, clipIndex));
        validateAssets(videoId, document);
        String json = write(document);
        Instant now = Instant.now();
        int changed = projectRepository.updateDocument(project.getId(), request.revision(), json, now);
        if (changed == 0) {
            throw new StaleProjectException(videoId, clipIndex);
        }
        long revision = request.revision() + 1;
        revisionRepository.save(new ProjectRevision(UUID.randomUUID(), project.getId(), revision, json, now));
        if (project.getStatus() != ProjectRenderStatus.RENDERING
                && project.getStatus() != ProjectRenderStatus.QUEUED) {
            project.setStatus(ProjectRenderStatus.DRAFT);
            project.setLastError(null);
        }
        project.setRevision(revision);
        project.setDocument(json);
        project.setUpdatedAt(now);
        return response(project);
    }

    @Transactional(readOnly = true)
    public List<RevisionResponse> revisions(UUID videoId, int clipIndex) {
        ClipProject project = required(videoId, clipIndex);
        return revisionRepository.findTop50ByProjectIdOrderByRevisionDesc(project.getId()).stream()
                .map(revision -> new RevisionResponse(revision.getRevision(), revision.getCreatedAt()))
                .toList();
    }

    @Transactional
    public ProjectResponse restore(UUID videoId, int clipIndex, long currentRevision, long targetRevision) {
        ClipProject project = required(videoId, clipIndex);
        ProjectRevision revision = revisionRepository.findByProjectIdAndRevision(project.getId(), targetRevision)
                .orElseThrow(() -> new InvalidProjectException("Revision does not exist: " + targetRevision));
        ProjectDocument document = read(revision.getDocument());
        return save(videoId, clipIndex, new SaveProjectRequest(currentRevision, document));
    }

    public ProjectResponse render(UUID videoId, int clipIndex) {
        ClipProject project = required(videoId, clipIndex);
        if (project.getStatus() == ProjectRenderStatus.QUEUED
                || project.getStatus() == ProjectRenderStatus.RENDERING) {
            return response(project);
        }
        ProjectDocument document = read(project.getDocument());
        validator.validate(document, projectFactory.scored(videoId, clipIndex));
        validateAssets(videoId, document);
        long revision = project.getRevision();
        project.setStatus(ProjectRenderStatus.QUEUED);
        project.setActiveRenderRevision(revision);
        project.setLastError(null);
        project.setUpdatedAt(Instant.now());
        projectRepository.save(project);
        startRender(project.getId(), revision, document);
        return response(project);
    }

    public Path exportPath(UUID videoId, int clipIndex, Long requestedRevision) {
        videoService.findById(videoId);
        return exportService.exportPath(videoId, clipIndex, requestedRevision);
    }

    private ClipProject create(UUID videoId, int clipIndex) {
        ProjectDocument document = projectFactory.create(videoId, clipIndex);
        validator.validate(document, projectFactory.scored(videoId, clipIndex));
        Instant now = Instant.now();
        String json = write(document);
        ClipProject project = new ClipProject(UUID.randomUUID(), videoId, clipIndex, json, 1,
                ProjectRenderStatus.DRAFT, null, null, null, now, now);
        try {
            projectRepository.save(project);
        } catch (DataIntegrityViolationException exception) {
            return required(videoId, clipIndex);
        }
        revisionRepository.save(new ProjectRevision(UUID.randomUUID(), project.getId(), 1, json, now));
        return project;
    }

    private void startRender(UUID projectId, long revision, ProjectDocument document) {
        Thread.ofVirtual().name("editor-render-" + projectId + "-" + revision).start(() -> {
            try {
                renders.acquire();
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                fail(projectId, revision, "Render was interrupted");
                return;
            }
            Path temporary = null;
            try {
                ClipProject current = projectRepository.findById(projectId).orElseThrow();
                if (current.getStatus() != ProjectRenderStatus.QUEUED
                        || current.getActiveRenderRevision() == null
                        || current.getActiveRenderRevision() != revision) {
                    return;
                }
                current.setStatus(ProjectRenderStatus.RENDERING);
                current.setUpdatedAt(Instant.now());
                projectRepository.save(current);
                Path output = exportService.path(current.getVideoId(), current.getClipIndex(), revision);
                temporary = exportService.temporaryPath(current.getVideoId(), current.getClipIndex(), revision);
                Files.createDirectories(output.getParent());
                ProjectDocument resolved = resolveAssets(current.getVideoId(), document);
                ScoredCandidate scored = projectFactory.scored(current.getVideoId(), current.getClipIndex());
                String title = videoRepository.findById(current.getVideoId()).map(Video::getTitle).orElse(null);
                renderer.render(storageService.resolve(current.getVideoId().toString(), Artifacts.SOURCE),
                        storageService.resolve(current.getVideoId().toString(), Artifacts.TRANSCRIPT), scored,
                        projectFactory.toPlan(resolved, current.getClipIndex()), title, temporary, resolved.audio());
                Files.move(temporary, output, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                complete(projectId, revision);
            } catch (Exception exception) {
                log.error("Editor render failed for project {} revision {}", projectId, revision, exception);
                discard(temporary);
                fail(projectId, revision, exception.getMessage() == null ? exception.toString() : exception.getMessage());
            } finally {
                renders.release();
            }
        });
    }

    private void complete(UUID projectId, long revision) {
        ClipProject project = projectRepository.findById(projectId).orElseThrow();
        project.setRenderedRevision(revision);
        project.setStatus(project.getRevision() == revision ? ProjectRenderStatus.READY : ProjectRenderStatus.DRAFT);
        project.setActiveRenderRevision(null);
        project.setLastError(null);
        project.setUpdatedAt(Instant.now());
        projectRepository.save(project);
    }

    private void fail(UUID projectId, long revision, String error) {
        ClipProject project = projectRepository.findById(projectId).orElseThrow();
        boolean current = project.getRevision() == revision;
        project.setStatus(current ? ProjectRenderStatus.FAILED : ProjectRenderStatus.DRAFT);
        project.setLastError(current ? error : null);
        project.setActiveRenderRevision(null);
        project.setUpdatedAt(Instant.now());
        projectRepository.save(project);
    }

    private void discard(Path temporary) {
        if (temporary == null) {
            return;
        }
        try {
            Files.deleteIfExists(temporary);
        } catch (IOException exception) {
            log.warn("Could not delete partial editor export {}", temporary, exception);
        }
    }

    private void validateAssets(UUID videoId, ProjectDocument document) {
        for (Shot shot : document.shots()) {
            if (shot.block() == ShotBlock.IMAGE && shot.imageQuery() != null
                    && shot.imageQuery().startsWith("asset:")) {
                assetService.resolveReference(videoId, shot.imageQuery());
            } else if (shot.imageQuery() != null && shot.imageQuery().startsWith("/")) {
                throw new InvalidProjectException("B-roll must use an uploaded editor asset");
            }
            if (shot.framing() != null) {
                resolveFraming(videoId, shot.framing());
            }
        }
        resolveFraming(videoId, document.framing());
        String font = document.captionStyle().appearance().fontAsset();
        if (font != null) {
            assetService.resolveReference(videoId, font, "font");
        }
        if (document.audio().musicPath() != null && !document.audio().musicPath().isBlank()) {
            assetService.resolveReference(videoId, document.audio().musicPath());
        }
    }

    private ProjectDocument resolveAssets(UUID videoId, ProjectDocument document) {
        List<Shot> shots = document.shots().stream().map(shot -> {
            Shot resolved = shot;
            if (shot.block() == ShotBlock.IMAGE && shot.imageQuery() != null
                    && shot.imageQuery().startsWith("asset:")) {
                String path = assetService.resolveReference(videoId, shot.imageQuery()).toString();
                resolved = new Shot(shot.id(), shot.in(), shot.out(), shot.block(), shot.headline(), shot.subline(),
                        shot.lines(), shot.logos(), path, shot.zoom(), shot.transition(), shot.type(), shot.speaker(),
                        shot.speakers(), shot.kinetic(), shot.focus(), shot.sourceIn(), shot.captions(),
                        shot.captionStyle(), shot.framing());
            }
            if (shot.framing() != null) {
                resolved = resolved.withFraming(resolveFraming(videoId, shot.framing()));
            }
            return resolved;
        }).toList();
        AudioMix audio = document.audio();
        if (audio.musicPath() != null && !audio.musicPath().isBlank()) {
            audio = new AudioMix(audio.sourceVolume(), audio.musicVolume(),
                    assetService.resolveReference(videoId, audio.musicPath()).toString());
        }
        CaptionStyle captions = document.captionStyle();
        CaptionAppearance appearance = captions.appearance();
        if (appearance.fontAsset() != null) {
            String path = assetService.resolveReference(videoId, appearance.fontAsset(), "font").toString();
            captions = captions.withAppearance(new CaptionAppearance(appearance.fontFamily(), path,
                    appearance.fontWeight(), appearance.textColor(), appearance.highlightColor(),
                    appearance.outlineColor(), appearance.outlineWidth(), appearance.shadowDepth(),
                    appearance.backgroundColor(), appearance.backgroundOpacity()));
        }
        return new ProjectDocument(document.sourceStart(), document.sourceDuration(), document.duration(),
                document.theme(), shots, document.captions(), captions, audio,
                resolveFraming(videoId, document.framing()));
    }

    private FramingStyle resolveFraming(UUID videoId, FramingStyle style) {
        if (style.backgroundAsset() == null) {
            return style;
        }
        String path = assetService.resolveReference(videoId, style.backgroundAsset(), "image").toString();
        return new FramingStyle(style.mode(), style.background(), style.backgroundColor(), style.backgroundEndColor(),
                path, style.foregroundScale(), style.verticalPosition(), style.blurStrength());
    }

    private ProjectResponse response(ClipProject project) {
        String exportUrl = project.getRenderedRevision() == null ? null
                : "/videos/%s/clips/%d/editor/export?revision=%d".formatted(project.getVideoId(), project.getClipIndex(),
                        project.getRenderedRevision());
        return new ProjectResponse(project.getVideoId(), project.getClipIndex(), project.getRevision(),
                project.getStatus(), project.getLastError(), project.getRenderedRevision(), read(project.getDocument()),
                assetService.list(project.getVideoId()),
                "/videos/" + project.getVideoId() + "/source", exportUrl, project.getUpdatedAt());
    }

    private ClipProject required(UUID videoId, int clipIndex) {
        videoService.findById(videoId);
        return projectRepository.findByVideoIdAndClipIndex(videoId, clipIndex)
                .orElseThrow(() -> new ProjectNotFoundException(videoId, clipIndex));
    }

    private ProjectDocument read(String json) {
        return objectMapper.readValue(json, ProjectDocument.class);
    }

    private String write(ProjectDocument document) {
        return objectMapper.writeValueAsString(document);
    }
}
