package ai.dashaun.kirinuki.account;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.ListCrudRepository;

import jakarta.persistence.LockModeType;

public interface WorkspaceRepository extends ListCrudRepository<Workspace, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Workspace> findWithLockById(UUID id);
}
