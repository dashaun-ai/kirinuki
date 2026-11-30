package ai.dashaun.kirinuki.editor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ProjectResponse(
        UUID videoId,
        int clipIndex,
        long revision,
        ProjectRenderStatus status,
        String lastError,
        Long renderedRevision,
        ProjectDocument document,
        List<AssetResponse> assets,
        String sourceUrl,
        String exportUrl,
        Instant updatedAt) {
}
