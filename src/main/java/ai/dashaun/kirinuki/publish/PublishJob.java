package ai.dashaun.kirinuki.publish;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "social_publish_job", uniqueConstraints =
        @UniqueConstraint(name = "uk_social_publish_clip_platform", columnNames = {"video_id", "clip_index", "platform"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class PublishJob {

    @Id
    private UUID id;

    @Column(nullable = false)
    private UUID workspaceId;

    @Column(nullable = false)
    private UUID videoId;

    @Column(nullable = false)
    private int clipIndex;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SocialPlatform platform;

    private UUID connectionId;

    @Column(nullable = false, length = 1024)
    private String sourcePath;

    @Column(nullable = false, columnDefinition = "text")
    private String content;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PublishStatus status;

    private Instant scheduledAt;

    @Column(nullable = false)
    private Instant nextAttemptAt;

    @Column(nullable = false)
    private int attempts;

    private String postId;

    @Column(length = 1024)
    private String postUrl;

    @Column(length = 1024)
    private String lastError;

    @Column(nullable = false, columnDefinition = "text")
    private String mediaToken;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;
}
