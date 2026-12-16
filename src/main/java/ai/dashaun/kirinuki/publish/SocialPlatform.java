package ai.dashaun.kirinuki.publish;

import java.util.List;
import java.util.Locale;

import ai.dashaun.kirinuki.content.ClipContent;
import ai.dashaun.kirinuki.content.LinkedInVariant;
import ai.dashaun.kirinuki.content.TikTokVariant;
import ai.dashaun.kirinuki.content.XVariant;
import ai.dashaun.kirinuki.content.YouTubeVariant;

public enum SocialPlatform {
    YOUTUBE("youtube", "YouTube", List.of(
            "https://www.googleapis.com/auth/youtube.upload",
            "https://www.googleapis.com/auth/youtube.readonly"),
            "https://accounts.google.com/o/oauth2/v2/auth", "https://oauth2.googleapis.com/token",
            "https://www.googleapis.com"),
    TIKTOK("tiktok", "TikTok", List.of("user.info.basic", "video.publish"),
            "https://www.tiktok.com/v2/auth/authorize/", "https://open.tiktokapis.com/v2/oauth/token/",
            "https://open.tiktokapis.com"),
    LINKEDIN("linkedin", "LinkedIn", List.of("openid", "profile", "w_member_social"),
            "https://www.linkedin.com/oauth/v2/authorization", "https://www.linkedin.com/oauth/v2/accessToken",
            "https://api.linkedin.com"),
    X("x", "X", List.of("tweet.read", "tweet.write", "users.read", "media.write", "offline.access"),
            "https://twitter.com/i/oauth2/authorize", "https://api.x.com/2/oauth2/token", "https://api.x.com"),
    INSTAGRAM("instagram", "Instagram", List.of("instagram_business_basic", "instagram_business_content_publish"),
            "https://api.instagram.com/oauth/authorize", "https://api.instagram.com/oauth/access_token",
            "https://graph.instagram.com");

    private final String id;
    private final String displayName;
    private final List<String> scopes;
    private final String defaultAuthorizationEndpoint;
    private final String defaultTokenEndpoint;
    private final String defaultApiEndpoint;

    SocialPlatform(String id, String displayName, List<String> scopes, String defaultAuthorizationEndpoint,
            String defaultTokenEndpoint, String defaultApiEndpoint) {
        this.id = id;
        this.displayName = displayName;
        this.scopes = scopes;
        this.defaultAuthorizationEndpoint = defaultAuthorizationEndpoint;
        this.defaultTokenEndpoint = defaultTokenEndpoint;
        this.defaultApiEndpoint = defaultApiEndpoint;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public List<String> scopes() {
        return scopes;
    }

    public String defaultAuthorizationEndpoint() {
        return defaultAuthorizationEndpoint;
    }

    public String defaultTokenEndpoint() {
        return defaultTokenEndpoint;
    }

    public String defaultApiEndpoint() {
        return defaultApiEndpoint;
    }

    public boolean supports(ClipContent content) {
        return switch (this) {
            case YOUTUBE -> content.platforms().stream().anyMatch(YouTubeVariant.class::isInstance);
            case TIKTOK -> content.platforms().stream().filter(TikTokVariant.class::isInstance)
                    .anyMatch(variant -> variant.platform().equalsIgnoreCase("TikTok"));
            case LINKEDIN -> content.platforms().stream().anyMatch(LinkedInVariant.class::isInstance);
            case X -> content.platforms().stream().anyMatch(XVariant.class::isInstance);
            case INSTAGRAM -> content.platforms().stream().filter(TikTokVariant.class::isInstance)
                    .anyMatch(variant -> variant.platform().equalsIgnoreCase("Instagram")
                            || variant.platform().equalsIgnoreCase("Reels"));
        };
    }

    public static SocialPlatform from(String value) {
        String normalized = value.toLowerCase(Locale.ROOT);
        for (SocialPlatform platform : values()) {
            if (platform.id.equals(normalized) || platform.name().toLowerCase(Locale.ROOT).equals(normalized)
                    || platform == X && normalized.equals("twitter")
                    || platform == YOUTUBE && normalized.equals("shorts")
                    || platform == INSTAGRAM && normalized.equals("reels")) {
                return platform;
            }
        }
        throw new SocialPublishingException("Unsupported social platform: " + value);
    }
}
