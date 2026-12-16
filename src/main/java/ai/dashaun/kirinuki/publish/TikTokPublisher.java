package ai.dashaun.kirinuki.publish;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import ai.dashaun.kirinuki.config.KirinukiSocialProperties;
import ai.dashaun.kirinuki.content.ClipContent;
import ai.dashaun.kirinuki.content.TikTokVariant;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class TikTokPublisher implements SocialPublisher {

    private final KirinukiSocialProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @org.springframework.beans.factory.annotation.Autowired
    public TikTokPublisher(KirinukiSocialProperties properties, RestClient.Builder restClientBuilder,
            ObjectMapper objectMapper) {
        this(properties, restClientBuilder.build(), objectMapper);
    }

    TikTokPublisher(KirinukiSocialProperties properties, RestClient restClient, ObjectMapper objectMapper) {
        this.properties = properties;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public SocialPlatform platform() {
        return SocialPlatform.TIKTOK;
    }

    @Override
    public SocialPublication publish(SocialPublishContext context) {
        TikTokVariant variant = variant(context.content());
        long videoSize = videoSize(context.clip());
        String privacy = privacy(context.accessToken());
        Map<String, Object> request = Map.of(
                "post_info", Map.of(
                        "title", title(variant),
                        "privacy_level", privacy,
                        "brand_content_toggle", false,
                        "brand_organic_toggle", false),
                "source_info", Map.of(
                        "source", "FILE_UPLOAD",
                        "video_size", videoSize,
                        "chunk_size", videoSize,
                        "total_chunk_count", 1));
        String response = restClient.post()
                .uri(properties.apiEndpoint(platform()) + "/v2/post/publish/video/init/")
                .header(HttpHeaders.AUTHORIZATION, bearer(context.accessToken()))
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(String.class);
        JsonNode root = objectMapper.readTree(response);
        String uploadUrl = root.path("data").path("upload_url").asText();
        String publishId = root.path("data").path("publish_id").asText();
        if (uploadUrl.isBlank() || publishId.isBlank()) {
            throw new SocialPublishingException("TikTok did not initialize publishing for clip "
                    + context.clip().clipIndex());
        }
        restClient.put()
                .uri(uploadUrl)
                .header(HttpHeaders.AUTHORIZATION, bearer(context.accessToken()))
                .header(HttpHeaders.CONTENT_RANGE, "bytes 0-" + (videoSize - 1) + "/" + videoSize)
                .contentType(MediaType.valueOf("video/mp4"))
                .body(new FileSystemResource(context.clip().source()))
                .retrieve()
                .toBodilessEntity();
        return new SocialPublication(publishId, null);
    }

    private String privacy(String accessToken) {
        String response = restClient.post().uri(properties.apiEndpoint(platform()) + "/v2/post/publish/creator_info/query/")
                .header(HttpHeaders.AUTHORIZATION, bearer(accessToken))
                .contentType(MediaType.APPLICATION_JSON)
                .body("{}")
                .retrieve().body(String.class);
        JsonNode data = objectMapper.readTree(response).path("data");
        List<String> options = data.path("privacy_level_options").valueStream().map(JsonNode::asText).toList();
        String configured = properties.provider(platform()).privacy();
        String requested = configured.isBlank() ? "SELF_ONLY" : configured;
        if (!options.contains(requested)) {
            throw new SocialPublishingException("TikTok privacy " + requested
                    + " is unavailable for this account. Choose one of the creator's available privacy options.");
        }
        return requested;
    }

    private long videoSize(PublishableClip clip) {
        try {
            return Files.size(clip.source());
        } catch (IOException exception) {
            throw new SocialPublishingException("Could not read clip " + clip.clipIndex() + " for TikTok publishing",
                    exception);
        }
    }

    private TikTokVariant variant(ClipContent content) {
        return content.platforms().stream().filter(TikTokVariant.class::isInstance)
                .filter(variant -> variant.platform().equalsIgnoreCase("TikTok"))
                .map(TikTokVariant.class::cast).findFirst()
                .orElseThrow(() -> new SocialPublishingException("No TikTok content exists for clip "
                        + content.clipIndex() + ". Add TikTok metadata before publishing."));
    }

    private String title(TikTokVariant variant) {
        String hashtags = String.join(" ", variant.hashtags().stream().map(tag -> "#" + tag).toList());
        return String.join("\n", variant.caption(), hashtags).strip();
    }

    private String bearer(String accessToken) {
        return "Bearer " + accessToken;
    }
}
