package ai.dashaun.kirinuki.editor;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "clip_project", uniqueConstraints = @UniqueConstraint(columnNames = {"video_id", "clip_index"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ClipProject {

    @Id
    private UUID id;

    @Column(nullable = false)
    private UUID videoId;

    @Column(nullable = false)
    private int clipIndex;

    @Column(nullable = false, columnDefinition = "text")
    private String document;

    @Column(nullable = false)
    private long revision;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ProjectRenderStatus status;

    private String lastError;

    private Long renderedRevision;

    private Long activeRenderRevision;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;
}
