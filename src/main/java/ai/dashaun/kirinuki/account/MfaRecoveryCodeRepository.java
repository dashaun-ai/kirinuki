package ai.dashaun.kirinuki.account;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MfaRecoveryCodeRepository extends JpaRepository<MfaRecoveryCode, UUID> {
    List<MfaRecoveryCode> findByUserIdAndUsedAtIsNull(UUID userId);
    void deleteByUserId(UUID userId);

    @Modifying
    @Query("update MfaRecoveryCode c set c.usedAt = :usedAt where c.userId = :userId and c.codeHash = :codeHash and c.usedAt is null")
    int consume(@Param("userId") UUID userId, @Param("codeHash") String codeHash, @Param("usedAt") Instant usedAt);
}
