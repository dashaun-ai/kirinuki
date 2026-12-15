package ai.dashaun.kirinuki.account;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.repository.ListCrudRepository;

public interface WorkspaceMembershipRepository extends ListCrudRepository<WorkspaceMembership, UUID> {

    List<WorkspaceMembership> findByUserId(UUID userId);

    List<WorkspaceMembership> findByUserIdOrderByCreatedAtAsc(UUID userId);

    List<WorkspaceMembership> findByWorkspaceId(UUID workspaceId);

    Optional<WorkspaceMembership> findByUserIdAndWorkspaceId(UUID userId, UUID workspaceId);
}
