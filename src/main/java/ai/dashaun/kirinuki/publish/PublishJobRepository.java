package ai.dashaun.kirinuki.publish;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PublishJobRepository extends JpaRepository<PublishJob, UUID> {

    List<PublishJob> findByVideoIdOrderByCreatedAtDesc(UUID videoId);

    Optional<PublishJob> findByVideoIdAndClipIndexAndPlatform(UUID videoId, int clipIndex, SocialPlatform platform);

    Optional<PublishJob> findByIdAndVideoIdAndWorkspaceId(UUID id, UUID videoId, UUID workspaceId);

    List<PublishJob> findTop50ByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAtAsc(PublishStatus status,
            Instant now);

    List<PublishJob> findByStatusAndUpdatedAtBefore(PublishStatus status, Instant staleBefore);

    @Modifying
    @Query("update PublishJob job set job.status = :processing, job.attempts = job.attempts + 1, "
            + "job.updatedAt = :now where job.id = :id and job.status = :queued and job.nextAttemptAt <= :now")
    int claim(@Param("id") UUID id, @Param("now") Instant now, @Param("queued") PublishStatus queued,
            @Param("processing") PublishStatus processing);
}
