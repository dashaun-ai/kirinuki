package ai.dashaun.kirinuki.content;

import java.util.List;
import java.util.Locale;

import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ValueDeserializer;

public final class PlatformVariantDeserializer extends ValueDeserializer<PlatformVariant> {

    @Override
    public PlatformVariant deserialize(JsonParser parser, DeserializationContext context) {
        JsonNode node = context.readTree(parser);
        String platform = text(node, "platform");
        String shape = shape(node, platform);
        return switch (shape) {
            case "x", "twitter" -> new XVariant(platform, text(node, "tweet", "caption"),
                    text(node, "threadSuggestion", "title"), strings(node, "hashtags"));
            case "youtube" -> new YouTubeVariant(platform, text(node, "title"),
                    text(node, "description", "caption"), strings(node, "seoTags", "hashtags"));
            case "linkedin" -> new LinkedInVariant(platform, text(node, "post", "caption"),
                    text(node, "carouselHook", "title"), strings(node, "hashtags"), text(node, "callToAction"));
            default -> new TikTokVariant(platform, text(node, "caption"), text(node, "hookText", "title"),
                    strings(node, "hashtags"));
        };
    }

    private String shape(JsonNode node, String platform) {
        String shape = text(node, "shape");
        return (shape.isBlank() ? platform : shape).toLowerCase(Locale.ROOT);
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? "" : value.asString();
    }

    private String text(JsonNode node, String field, String legacyField) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return text(node, legacyField);
        }
        return value.asString();
    }

    private List<String> strings(JsonNode node, String field) {
        JsonNode values = node.get(field);
        if (values == null || !values.isArray()) {
            return List.of();
        }
        return values.valueStream().map(JsonNode::asString).toList();
    }

    private List<String> strings(JsonNode node, String field, String legacyField) {
        JsonNode values = node.get(field);
        return values == null || !values.isArray() ? strings(node, legacyField) : strings(node, field);
    }
}
