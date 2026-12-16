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
@Table(name = "social_connection", uniqueConstraints =
        @UniqueConstraint(name = "uk_social_connection_workspace_platform", columnNames = {"workspace_id", "platform"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class SocialConnection {

    @Id
    private UUID id;

    @Column(nullable = false)
    private UUID workspaceId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SocialPlatform platform;

    @Column(nullable = false, length = 256)
    private String externalAccountId;

    @Column(nullable = false, length = 256)
    private String externalAccountName;

    @Column(nullable = false, columnDefinition = "text")
    private String accessToken;

    @Column(columnDefinition = "text")
    private String refreshToken;

    private Instant tokenExpiresAt;

    @Column(nullable = false, columnDefinition = "text")
    private String scopes;

    @Column(nullable = false)
    private boolean autoPublish;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;
}
