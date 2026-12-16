package ai.dashaun.kirinuki.publish;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import jakarta.persistence.LockModeType;

public interface SocialConnectionRepository extends JpaRepository<SocialConnection, UUID> {

    List<SocialConnection> findByWorkspaceIdOrderByPlatform(UUID workspaceId);

    List<SocialConnection> findByWorkspaceIdAndAutoPublishTrue(UUID workspaceId);

    Optional<SocialConnection> findByWorkspaceIdAndPlatform(UUID workspaceId, SocialPlatform platform);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<SocialConnection> findLockedById(UUID id);
}
