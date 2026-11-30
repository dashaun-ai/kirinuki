package ai.dashaun.kirinuki.editor;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "project_revision", uniqueConstraints = @UniqueConstraint(columnNames = {"project_id", "revision"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ProjectRevision {

    @Id
    private UUID id;

    @Column(nullable = false)
    private UUID projectId;

    @Column(nullable = false)
    private long revision;

    @Column(nullable = false, columnDefinition = "text")
    private String document;

    @Column(nullable = false)
    private Instant createdAt;
}
