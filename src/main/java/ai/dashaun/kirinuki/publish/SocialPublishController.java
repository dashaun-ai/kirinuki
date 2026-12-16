package ai.dashaun.kirinuki.publish;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/videos/{videoId}/publications")
public class SocialPublishController {

    private final SocialPostService socialPostService;

    public SocialPublishController(SocialPostService socialPostService) {
        this.socialPostService = socialPostService;
    }

    @GetMapping
    public List<PublishJobResponse> list(@PathVariable UUID videoId) {
        return socialPostService.list(videoId);
    }

    @PostMapping("/{clipIndex}")
    public ResponseEntity<Void> publish(@PathVariable UUID videoId, @PathVariable int clipIndex,
            @RequestBody PublishRequest request) {
        if (request == null || request.platform() == null) {
            throw new SocialPublishingException("Choose a social platform before publishing.");
        }
        socialPostService.request(videoId, clipIndex, request.platform(), request.scheduledAt());
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/jobs/{jobId}/retry")
    public PublishJobResponse retry(@PathVariable UUID videoId, @PathVariable UUID jobId) {
        socialPostService.retry(videoId, jobId);
        return socialPostService.list(videoId).stream().filter(job -> job.id().equals(jobId)).findFirst().orElseThrow();
    }

    @DeleteMapping("/jobs/{jobId}")
    public ResponseEntity<Void> cancel(@PathVariable UUID videoId, @PathVariable UUID jobId) {
        socialPostService.cancel(videoId, jobId);
        return ResponseEntity.noContent().build();
    }

    public record PublishRequest(SocialPlatform platform, Instant scheduledAt) {
    }
}
