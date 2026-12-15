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
@Table(name = "federated_identity")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class FederatedIdentity {
    @Id private UUID id;
    @Column(nullable = false, length = 100) private String registrationId;
    @Column(nullable = false, length = 255) private String subject;
    @Column(nullable = false) private UUID userId;
    @Column(nullable = false) private Instant createdAt;
}
