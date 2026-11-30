package ai.dashaun.kirinuki.editor;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.repository.ListCrudRepository;

public interface ProjectRevisionRepository extends ListCrudRepository<ProjectRevision, UUID> {

    List<ProjectRevision> findTop50ByProjectIdOrderByRevisionDesc(UUID projectId);

    Optional<ProjectRevision> findByProjectIdAndRevision(UUID projectId, long revision);
}
