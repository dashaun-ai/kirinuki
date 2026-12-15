package ai.dashaun.kirinuki.account;

import java.util.UUID;

public record WorkspaceSummary(UUID id, String name, WorkspaceRole role, boolean active) {
}
