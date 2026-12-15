package ai.dashaun.kirinuki.video;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.repository.ListCrudRepository;

import ai.dashaun.kirinuki.pipeline.PipelineStatus;

public interface VideoRepository extends ListCrudRepository<Video, UUID> {

    boolean existsByYoutubeIdAndWorkspaceId(String youtubeId, UUID workspaceId);

    Optional<Video> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    boolean existsByIdAndWorkspaceId(UUID id, UUID workspaceId);

    List<Video> findAllByWorkspaceIdOrderByIngestedAtDesc(UUID workspaceId);

    List<Video> findByStatusIn(Collection<PipelineStatus> statuses);
}
