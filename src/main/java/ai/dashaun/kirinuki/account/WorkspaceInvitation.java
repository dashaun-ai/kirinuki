package ai.dashaun.kirinuki.account;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "workspace_invitation")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class WorkspaceInvitation {
    @Id private UUID id;
    @Column(nullable = false) private UUID workspaceId;
    @Column(nullable = false, length = 320) private String normalizedEmail;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private WorkspaceRole role;
    @Column(nullable = false, unique = true, length = 64) private String tokenHash;
    @Column(nullable = false) private UUID invitedBy;
    @Column(nullable = false) private Instant expiresAt;
    private Instant acceptedAt;
    @Column(nullable = false) private Instant createdAt;
}
