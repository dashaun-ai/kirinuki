package ai.dashaun.kirinuki.publish;

public record SocialConnectionView(SocialPlatform platform, String displayName, boolean configured, boolean connected,
        String accountName, boolean autoPublish) {
}
