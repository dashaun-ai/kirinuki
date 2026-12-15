package ai.dashaun.kirinuki.account;

import java.util.UUID;

public record AccountRegistration(UUID userId, UUID workspaceId, String email) {
}
