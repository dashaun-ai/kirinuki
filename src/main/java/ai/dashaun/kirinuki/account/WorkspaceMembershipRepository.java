package ai.dashaun.kirinuki.account;

import java.util.List;
import java.util.UUID;

import org.springframework.data.repository.ListCrudRepository;

public interface WorkspaceMembershipRepository extends ListCrudRepository<WorkspaceMembership, UUID> {

    List<WorkspaceMembership> findByUserId(UUID userId);
}
