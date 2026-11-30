package ai.dashaun.kirinuki.content;

import tools.jackson.databind.annotation.JsonDeserialize;

@JsonDeserialize(using = PlatformVariantDeserializer.class)
public sealed interface PlatformVariant permits XVariant, YouTubeVariant, LinkedInVariant, TikTokVariant {

    String platform();

    default String shape() {
        return switch (this) {
            case XVariant x -> "x";
            case YouTubeVariant y -> "youtube";
            case LinkedInVariant l -> "linkedin";
            case TikTokVariant t -> "tiktok";
        };
    }
}
