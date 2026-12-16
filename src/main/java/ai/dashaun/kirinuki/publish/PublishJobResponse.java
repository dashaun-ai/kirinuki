package ai.dashaun.kirinuki.publish;

import java.time.Instant;
import java.util.UUID;

public record PublishJobResponse(UUID id, int clipIndex, SocialPlatform platform, String displayName,
        PublishStatus status, Instant scheduledAt, int attempts, String postId, String postUrl, String lastError) {

    static PublishJobResponse from(PublishJob job) {
        return new PublishJobResponse(job.getId(), job.getClipIndex(), job.getPlatform(),
                job.getPlatform().displayName(), job.getStatus(), job.getScheduledAt(), job.getAttempts(),
                job.getPostId(), job.getPostUrl(), job.getLastError());
    }
}
