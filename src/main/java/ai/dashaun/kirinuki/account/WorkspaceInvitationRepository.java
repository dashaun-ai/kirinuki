package ai.dashaun.kirinuki.account;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WorkspaceInvitationRepository extends JpaRepository<WorkspaceInvitation, UUID> {
    Optional<WorkspaceInvitation> findByTokenHash(String tokenHash);
    List<WorkspaceInvitation> findByWorkspaceIdAndAcceptedAtIsNullOrderByCreatedAtDesc(UUID workspaceId);
    List<WorkspaceInvitation> findByWorkspaceIdAndNormalizedEmailAndAcceptedAtIsNull(UUID workspaceId, String email);

    @Modifying
    @Query("update WorkspaceInvitation i set i.acceptedAt = :acceptedAt where i.id = :id and i.acceptedAt is null and i.expiresAt > :acceptedAt")
    int consume(@Param("id") UUID id, @Param("acceptedAt") Instant acceptedAt);
}
