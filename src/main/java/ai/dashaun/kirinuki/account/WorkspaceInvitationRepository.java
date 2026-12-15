package ai.dashaun.kirinuki.account;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkspaceInvitationRepository extends JpaRepository<WorkspaceInvitation, UUID> {
    Optional<WorkspaceInvitation> findByTokenHash(String tokenHash);
    List<WorkspaceInvitation> findByWorkspaceIdAndAcceptedAtIsNullOrderByCreatedAtDesc(UUID workspaceId);
    List<WorkspaceInvitation> findByWorkspaceIdAndNormalizedEmailAndAcceptedAtIsNull(UUID workspaceId, String email);
}
