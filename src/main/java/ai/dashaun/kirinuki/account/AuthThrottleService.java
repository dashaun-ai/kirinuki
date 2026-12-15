package ai.dashaun.kirinuki.account;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthThrottleService {
    private final AuthThrottleRepository repository;
    private final SecureTokens tokens;
    private final AccountProperties properties;
    private final Clock clock;

    public AuthThrottleService(AuthThrottleRepository repository, SecureTokens tokens,
            AccountProperties properties, Clock clock) {
        this.repository = repository;
        this.tokens = tokens;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Duration check(String scope, String identity, String address) {
        if (!properties.throttle().enabled()) return Duration.ZERO;
        Instant now = clock.instant();
        return repository.findById(key(scope, identity, address))
                .map(AuthThrottle::getLockedUntil).filter(now::isBefore)
                .map(until -> Duration.between(now, until)).orElse(Duration.ZERO);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void failed(String scope, String identity, String address) {
        if (!properties.throttle().enabled()) return;
        String key = key(scope, identity, address);
        Instant now = clock.instant();
        AuthThrottle throttle = repository.findWithLockByKeyHash(key).orElseGet(() -> {
            AuthThrottle created = new AuthThrottle(key, 0, now, null);
            repository.saveAndFlush(created);
            return repository.findWithLockByKeyHash(key).orElseThrow();
        });
        if (throttle.getLockedUntil() != null && now.isBefore(throttle.getLockedUntil())) return;
        Duration lockout = properties.throttle().lockout();
        if (throttle.getWindowStartedAt().plus(lockout).isBefore(now)) {
            throttle.setWindowStartedAt(now);
            throttle.setFailureCount(0);
            throttle.setLockedUntil(null);
        }
        int failures = throttle.getFailureCount() + 1;
        throttle.setFailureCount(failures);
        if (failures >= properties.throttle().maxFailures()) throttle.setLockedUntil(now.plus(lockout));
    }

    @Transactional
    public void succeeded(String scope, String identity, String address) {
        repository.deleteById(key(scope, identity, address));
    }

    private String key(String scope, String identity, String address) {
        return tokens.hash(scope + "|" + (identity == null ? "" : identity.strip().toLowerCase(Locale.ROOT))
                + "|" + (address == null ? "" : address));
    }
}
