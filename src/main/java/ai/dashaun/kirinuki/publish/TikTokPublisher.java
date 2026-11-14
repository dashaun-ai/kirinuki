package ai.dashaun.kirinuki.publish;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import ai.dashaun.kirinuki.common.KirinukiException;
import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;
import ai.dashaun.kirinuki.content.ClipContent;
import ai.dashaun.kirinuki.content.TikTokVariant;
import ai.dashaun.kirinuki.video.Video;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class TikTokPublisher implements SocialPublisher {

    private final KirinukiPipelineProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public TikTokPublisher(KirinukiPipelineProperties properties, RestClient.Builder restClientBuilder,
            ObjectMapper objectMapper) {
        this.properties = properties;
        this.restClient = restClientBuilder.build();
        this.objectMapper = objectMapper;
    }

    TikTokPublisher(KirinukiPipelineProperties properties, RestClient restClient, ObjectMapper objectMapper) {
        this.properties = properties;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public String platform() {
        return "TikTok";
    }

    @Override
    public boolean enabled() {
        KirinukiPipelineProperties.Social.TikTok tiktok = properties.social().tiktok();
        return tiktok.enabled() && !tiktok.accessToken().isBlank();
    }

    @Override
    public void publish(Video video, PublishableClip clip, ClipContent content) {
        if (!enabled()) {
            return;
        }
        TikTokVariant variant = content.platforms().stream()
                .filter(TikTokVariant.class::isInstance)
                .map(TikTokVariant.class::cast)
                .findFirst()
                .orElseThrow(() -> new KirinukiException("No TikTok content for clip " + clip.clipIndex()));
        KirinukiPipelineProperties.Social.TikTok tiktok = properties.social().tiktok();
        long videoSize = videoSize(clip);
        Map<String, Object> request = Map.of(
                "post_info", Map.of(
                        "title", title(variant),
                        "privacy_level", tiktok.privacyLevel()),
                "source_info", Map.of(
                        "source", "FILE_UPLOAD",
                        "video_size", videoSize,
                        "chunk_size", videoSize,
                        "total_chunk_count", 1));
        String response = restClient.post()
                .uri(tiktok.endpoint())
                .header(HttpHeaders.AUTHORIZATION, bearerToken(tiktok.accessToken()))
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(String.class);
        JsonNode root = objectMapper.readTree(response);
        String uploadUrl = root.path("data").path("upload_url").asText();
        if (uploadUrl.isBlank()) {
            throw new KirinukiException("TikTok did not return an upload URL for clip " + clip.clipIndex());
        }
        restClient.put()
                .uri(uploadUrl)
                .header(HttpHeaders.AUTHORIZATION, bearerToken(tiktok.accessToken()))
                .header(HttpHeaders.CONTENT_RANGE, "bytes 0-" + (videoSize - 1) + "/" + videoSize)
                .contentType(MediaType.valueOf("video/mp4"))
                .body(new FileSystemResource(clip.source()))
                .retrieve()
                .toBodilessEntity();
    }

    private long videoSize(PublishableClip clip) {
        try {
            return Files.size(clip.source());
        } catch (IOException exception) {
            throw new KirinukiException("Could not read clip " + clip.clipIndex() + " for TikTok publishing", exception);
        }
    }

    private String title(TikTokVariant variant) {
        return String.join("\n", variant.caption(), variant.hookText()).strip();
    }

    private String bearerToken(String accessToken) {
        return "Bearer " + accessToken;
    }
}
