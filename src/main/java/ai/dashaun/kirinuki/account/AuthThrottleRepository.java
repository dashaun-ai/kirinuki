package ai.dashaun.kirinuki.account;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

public interface AuthThrottleRepository extends JpaRepository<AuthThrottle, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<AuthThrottle> findWithLockByKeyHash(String keyHash);
    long deleteByWindowStartedAtBefore(Instant cutoff);
}
