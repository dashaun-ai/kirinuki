package ai.dashaun.kirinuki.publish;

import java.net.URI;
import java.util.Map;

import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import ai.dashaun.kirinuki.config.KirinukiSocialProperties;
import ai.dashaun.kirinuki.content.ClipContent;
import ai.dashaun.kirinuki.content.YouTubeVariant;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class YouTubePublisher implements SocialPublisher {

    private final KirinukiSocialProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @org.springframework.beans.factory.annotation.Autowired
    public YouTubePublisher(KirinukiSocialProperties properties, RestClient.Builder restClientBuilder,
            ObjectMapper objectMapper) {
        this(properties, restClientBuilder.build(), objectMapper);
    }

    YouTubePublisher(KirinukiSocialProperties properties, RestClient restClient, ObjectMapper objectMapper) {
        this.properties = properties;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public SocialPlatform platform() {
        return SocialPlatform.YOUTUBE;
    }

    @Override
    public SocialPublication publish(SocialPublishContext context) {
        YouTubeVariant variant = variant(context.content());
        KirinukiSocialProperties.Provider provider = properties.provider(platform());
        Map<String, Object> request = Map.of(
                "snippet", Map.of(
                        "title", variant.title(),
                        "description", variant.description(),
                        "tags", variant.seoTags(),
                        "categoryId", provider.categoryId().isBlank() ? "28" : provider.categoryId()),
                "status", Map.of(
                        "privacyStatus", provider.privacy().isBlank() ? "private" : provider.privacy(),
                        "selfDeclaredMadeForKids", false));
        ResponseEntity<Void> response = restClient.post()
                .uri(properties.apiEndpoint(platform())
                        + "/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status")
                .header(HttpHeaders.AUTHORIZATION, bearer(context.accessToken()))
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .toBodilessEntity();
        URI location = response.getHeaders().getLocation();
        if (location == null) {
            throw new SocialPublishingException("YouTube did not return an upload location for clip "
                    + context.clip().clipIndex());
        }
        String uploaded = restClient.put()
                .uri(location)
                .header(HttpHeaders.AUTHORIZATION, bearer(context.accessToken()))
                .contentType(MediaType.valueOf("video/mp4"))
                .body(new FileSystemResource(context.clip().source()))
                .retrieve()
                .body(String.class);
        String id = objectMapper.readTree(uploaded).path("id").asText();
        if (id.isBlank()) {
            throw new SocialPublishingException("YouTube did not return a video id for clip " + context.clip().clipIndex());
        }
        return new SocialPublication(id, "https://youtu.be/" + id);
    }

    private YouTubeVariant variant(ClipContent content) {
        return content.platforms().stream().filter(YouTubeVariant.class::isInstance).map(YouTubeVariant.class::cast)
                .findFirst().orElseThrow(() -> new SocialPublishingException("No YouTube content exists for clip "
                        + content.clipIndex() + ". Add YouTube metadata before publishing."));
    }

    private String bearer(String accessToken) {
        return "Bearer " + accessToken;
    }
}
