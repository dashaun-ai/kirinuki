package ai.dashaun.kirinuki.account;

import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "auth_throttle")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class AuthThrottle {
    @Id private String keyHash;
    private int failureCount;
    private Instant windowStartedAt;
    private Instant lockedUntil;
}
