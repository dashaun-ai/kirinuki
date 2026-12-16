package ai.dashaun.kirinuki.publish;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.UUID;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PublishMediaController {

    private final PublishJobRepository repository;
    private final SocialTokenCipher cipher;

    public PublishMediaController(PublishJobRepository repository, SocialTokenCipher cipher) {
        this.repository = repository;
        this.cipher = cipher;
    }

    @GetMapping("/public/media/{jobId}/{token}")
    public ResponseEntity<Resource> media(@PathVariable UUID jobId, @PathVariable String token) {
        return repository.findById(jobId)
                .filter(job -> job.getPlatform() == SocialPlatform.INSTAGRAM)
                .filter(job -> job.getStatus() == PublishStatus.QUEUED || job.getStatus() == PublishStatus.PROCESSING)
                .filter(job -> matches(cipher.decrypt(job.getMediaToken()), token))
                .map(PublishJob::getSourcePath)
                .map(Path::of)
                .filter(Files::isRegularFile)
                .map(path -> ResponseEntity.ok()
                        .contentType(MediaType.valueOf("video/mp4"))
                        .contentLength(length(path))
                        .cacheControl(CacheControl.noStore())
                        .body((Resource) new FileSystemResource(path)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    private boolean matches(String expected, String provided) {
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), provided.getBytes(StandardCharsets.UTF_8));
    }

    private long length(Path path) {
        try {
            return Files.size(path);
        } catch (Exception exception) {
            return -1;
        }
    }
}
