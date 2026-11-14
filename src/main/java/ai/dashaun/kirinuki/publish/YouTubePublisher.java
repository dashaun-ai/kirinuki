package ai.dashaun.kirinuki.publish;

import java.net.URI;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import ai.dashaun.kirinuki.common.KirinukiException;
import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;
import ai.dashaun.kirinuki.content.ClipContent;
import ai.dashaun.kirinuki.content.YouTubeVariant;
import ai.dashaun.kirinuki.video.Video;

@Component
public class YouTubePublisher implements SocialPublisher {

    private final KirinukiPipelineProperties properties;
    private final RestClient restClient;

    @Autowired
    public YouTubePublisher(KirinukiPipelineProperties properties, RestClient.Builder restClientBuilder) {
        this.properties = properties;
        this.restClient = restClientBuilder.build();
    }

    YouTubePublisher(KirinukiPipelineProperties properties, RestClient restClient) {
        this.properties = properties;
        this.restClient = restClient;
    }

    @Override
    public String platform() {
        return "YouTube";
    }

    @Override
    public boolean enabled() {
        KirinukiPipelineProperties.Social.YouTube youtube = properties.social().youtube();
        return youtube.enabled() && !youtube.accessToken().isBlank();
    }

    @Override
    public void publish(Video video, PublishableClip clip, ClipContent content) {
        if (!enabled()) {
            return;
        }
        YouTubeVariant variant = content.platforms().stream()
                .filter(YouTubeVariant.class::isInstance)
                .map(YouTubeVariant.class::cast)
                .findFirst()
                .orElseThrow(() -> new KirinukiException("No YouTube content for clip " + clip.clipIndex()));
        KirinukiPipelineProperties.Social.YouTube youtube = properties.social().youtube();
        Map<String, Object> request = Map.of(
                "snippet", Map.of(
                        "title", variant.title(),
                        "description", variant.description(),
                        "tags", variant.seoTags(),
                        "categoryId", youtube.categoryId()),
                "status", Map.of(
                        "privacyStatus", youtube.privacyStatus(),
                        "selfDeclaredMadeForKids", false));
        ResponseEntity<Void> response = restClient.post()
                .uri(youtube.endpoint())
                .header(HttpHeaders.AUTHORIZATION, bearerToken(youtube.accessToken()))
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .toBodilessEntity();
        URI location = response.getHeaders().getLocation();
        if (location == null) {
            throw new KirinukiException("YouTube did not return an upload location for clip " + clip.clipIndex());
        }
        restClient.put()
                .uri(location)
                .header(HttpHeaders.AUTHORIZATION, bearerToken(youtube.accessToken()))
                .contentType(MediaType.valueOf("video/mp4"))
                .body(new FileSystemResource(clip.source()))
                .retrieve()
                .toBodilessEntity();
    }

    private String bearerToken(String accessToken) {
        return "Bearer " + accessToken;
    }
}
