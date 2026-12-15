package ai.dashaun.kirinuki.account;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "app_user")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class AppUser {

    @Id
    private UUID id;

    @Column(nullable = false, length = 320)
    private String email;

    @Column(nullable = false, unique = true, length = 320)
    private String normalizedEmail;

    @Column(nullable = false, length = 100)
    private String passwordHash;

    @Column(nullable = false, length = 120)
    private String displayName;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private boolean emailVerified;

    private UUID activeWorkspaceId;

    @Column(length = 64)
    private String mfaSecret;

    @Column(nullable = false)
    private boolean mfaEnabled;

    @Column(nullable = false)
    private UUID securityStamp;

    public AppUser(UUID id, String email, String normalizedEmail, String passwordHash, String displayName,
            Instant createdAt) {
        this(id, email, normalizedEmail, passwordHash, displayName, createdAt, false, null, null, false,
                UUID.randomUUID());
    }
}
