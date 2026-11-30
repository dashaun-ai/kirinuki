package ai.dashaun.kirinuki.editor;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/videos/{videoId}/clips/{clipIndex}/editor")
public class EditorApiController {

    private final EditorProjectService projectService;

    public EditorApiController(EditorProjectService projectService) {
        this.projectService = projectService;
    }

    @GetMapping("/project")
    public ProjectResponse project(@PathVariable UUID videoId, @PathVariable int clipIndex) {
        return projectService.get(videoId, clipIndex);
    }

    @PutMapping("/project")
    public ProjectResponse save(@PathVariable UUID videoId, @PathVariable int clipIndex,
            @RequestBody SaveProjectRequest request) {
        return projectService.save(videoId, clipIndex, request);
    }

    @PostMapping("/render")
    public ResponseEntity<ProjectResponse> render(@PathVariable UUID videoId, @PathVariable int clipIndex) {
        return ResponseEntity.accepted().body(projectService.render(videoId, clipIndex));
    }

    @GetMapping("/revisions")
    public List<RevisionResponse> revisions(@PathVariable UUID videoId, @PathVariable int clipIndex) {
        return projectService.revisions(videoId, clipIndex);
    }

    @PostMapping("/revisions/{targetRevision}/restore")
    public ProjectResponse restore(@PathVariable UUID videoId, @PathVariable int clipIndex,
            @PathVariable long targetRevision, @RequestBody RestoreProjectRequest request) {
        return projectService.restore(videoId, clipIndex, request.revision(), targetRevision);
    }

    @GetMapping("/export")
    public ResponseEntity<Resource> export(@PathVariable UUID videoId, @PathVariable int clipIndex,
            @RequestParam(required = false) Long revision) {
        Path path = projectService.exportPath(videoId, clipIndex, revision);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("video/mp4"))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(path.getFileName().toString()).build().toString())
                .body(new FileSystemResource(path));
    }
}
