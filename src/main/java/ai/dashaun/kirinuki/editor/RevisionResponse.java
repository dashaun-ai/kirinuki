package ai.dashaun.kirinuki.editor;

import java.time.Instant;

public record RevisionResponse(long revision, Instant createdAt) {
}
