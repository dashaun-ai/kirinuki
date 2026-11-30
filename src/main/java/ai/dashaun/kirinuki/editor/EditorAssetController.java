package ai.dashaun.kirinuki.editor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/videos/{videoId}/editor/assets")
public class EditorAssetController {

    private final EditorAssetService assetService;

    public EditorAssetController(EditorAssetService assetService) {
        this.assetService = assetService;
    }

    @GetMapping
    public List<AssetResponse> list(@PathVariable UUID videoId) {
        return assetService.list(videoId);
    }

    @PostMapping
    public ResponseEntity<AssetResponse> upload(@PathVariable UUID videoId, @RequestParam MultipartFile file) {
        return ResponseEntity.status(org.springframework.http.HttpStatus.CREATED)
                .body(assetService.upload(videoId, file));
    }

    @GetMapping("/{filename}")
    public ResponseEntity<Resource> asset(@PathVariable UUID videoId, @PathVariable String filename)
            throws IOException {
        Path path = assetService.resolve(videoId, filename);
        String contentType = Files.probeContentType(path);
        String assetName = path.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
        if (assetName.endsWith(".ttf")) {
            contentType = "font/ttf";
        } else if (assetName.endsWith(".otf")) {
            contentType = "font/otf";
        }
        MediaType mediaType = contentType == null ? MediaType.APPLICATION_OCTET_STREAM
                : MediaType.parseMediaType(contentType);
        return ResponseEntity.ok().contentType(mediaType).body(new FileSystemResource(path));
    }
}
