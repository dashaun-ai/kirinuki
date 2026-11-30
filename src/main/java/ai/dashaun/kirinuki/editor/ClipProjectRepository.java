package ai.dashaun.kirinuki.editor;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.ListCrudRepository;
import org.springframework.data.repository.query.Param;

public interface ClipProjectRepository extends ListCrudRepository<ClipProject, UUID> {

    Optional<ClipProject> findByVideoIdAndClipIndex(UUID videoId, int clipIndex);

    List<ClipProject> findByStatusIn(Collection<ProjectRenderStatus> statuses);

    @Modifying
    @Query("""
            update ClipProject project
               set project.document = :document,
                   project.revision = project.revision + 1,
                   project.updatedAt = :updatedAt
             where project.id = :id and project.revision = :expectedRevision
            """)
    int updateDocument(@Param("id") UUID id, @Param("expectedRevision") long expectedRevision,
            @Param("document") String document, @Param("updatedAt") java.time.Instant updatedAt);
}
