package ai.dashaun.kirinuki.account;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountTokenRepository extends JpaRepository<AccountToken, UUID> {
    Optional<AccountToken> findByTokenHashAndPurpose(String tokenHash, AccountToken.Purpose purpose);
    List<AccountToken> findByUserIdAndPurposeAndUsedAtIsNull(UUID userId, AccountToken.Purpose purpose);
    long deleteByExpiresAtBefore(Instant cutoff);

    @Modifying
    @Query("update AccountToken t set t.usedAt = :usedAt where t.id = :id and t.usedAt is null")
    int consume(@Param("id") UUID id, @Param("usedAt") Instant usedAt);
}
