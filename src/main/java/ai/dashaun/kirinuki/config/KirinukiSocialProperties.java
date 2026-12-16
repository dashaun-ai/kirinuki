package ai.dashaun.kirinuki.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import ai.dashaun.kirinuki.publish.SocialPlatform;

@ConfigurationProperties(prefix = "kirinuki.social")
public record KirinukiSocialProperties(
        @DefaultValue("${APP_BASE_URL:http://localhost:8080}") String baseUrl,
        @DefaultValue("${SOCIAL_TOKEN_ENCRYPTION_KEY:}") String tokenEncryptionKey,
        @DefaultValue("15s") Duration pollInterval,
        @DefaultValue("5") int maxAttempts,
        @DefaultValue Provider youtube,
        @DefaultValue Provider tiktok,
        @DefaultValue Provider linkedin,
        @DefaultValue Provider x,
        @DefaultValue Provider instagram) {

    public Provider provider(SocialPlatform platform) {
        return switch (platform) {
            case YOUTUBE -> youtube;
            case TIKTOK -> tiktok;
            case LINKEDIN -> linkedin;
            case X -> x;
            case INSTAGRAM -> instagram;
        };
    }

    public String authorizationEndpoint(SocialPlatform platform) {
        String configured = provider(platform).authorizationEndpoint();
        return configured.isBlank() ? platform.defaultAuthorizationEndpoint() : configured;
    }

    public String tokenEndpoint(SocialPlatform platform) {
        String configured = provider(platform).tokenEndpoint();
        return configured.isBlank() ? platform.defaultTokenEndpoint() : configured;
    }

    public String apiEndpoint(SocialPlatform platform) {
        String configured = provider(platform).apiEndpoint();
        return (configured.isBlank() ? platform.defaultApiEndpoint() : configured).replaceAll("/$", "");
    }

    public record Provider(
            @DefaultValue("") String clientId,
            @DefaultValue("") String clientSecret,
            @DefaultValue("") String authorizationEndpoint,
            @DefaultValue("") String tokenEndpoint,
            @DefaultValue("") String apiEndpoint,
            @DefaultValue("") String privacy,
            @DefaultValue("") String categoryId,
            @DefaultValue("") String version) {

        public boolean configured() {
            return !clientId.isBlank() && !clientSecret.isBlank();
        }
    }
}
