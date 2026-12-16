package ai.dashaun.kirinuki.publish;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import ai.dashaun.kirinuki.config.KirinukiSocialProperties;
import ai.dashaun.kirinuki.content.ClipContent;
import ai.dashaun.kirinuki.content.LinkedInVariant;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class LinkedInPublisher implements SocialPublisher {

    private final KirinukiSocialProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @org.springframework.beans.factory.annotation.Autowired
    public LinkedInPublisher(KirinukiSocialProperties properties, RestClient.Builder restClientBuilder,
            ObjectMapper objectMapper) {
        this(properties, restClientBuilder.build(), objectMapper);
    }

    LinkedInPublisher(KirinukiSocialProperties properties, RestClient restClient, ObjectMapper objectMapper) {
        this.properties = properties;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public SocialPlatform platform() {
        return SocialPlatform.LINKEDIN;
    }

    @Override
    public SocialPublication publish(SocialPublishContext context) {
        LinkedInVariant variant = context.content().platforms().stream().filter(LinkedInVariant.class::isInstance)
                .map(LinkedInVariant.class::cast).findFirst()
                .orElseThrow(() -> new SocialPublishingException("No LinkedIn content exists for clip "
                        + context.clip().clipIndex() + ". Add LinkedIn metadata before publishing."));
        String owner = "urn:li:person:" + context.externalAccountId();
        String video = upload(context, owner, variant.carouselHook());
        Map<String, Object> post = Map.of(
                "author", owner,
                "commentary", commentary(variant),
                "visibility", "PUBLIC",
                "distribution", Map.of("feedDistribution", "MAIN_FEED", "targetEntities", List.of(),
                        "thirdPartyDistributionChannels", List.of()),
                "content", Map.of("media", Map.of("title", variant.carouselHook(), "id", video)),
                "lifecycleState", "PUBLISHED",
                "isReshareDisabledByAuthor", false);
        ResponseEntity<Void> response = restClient.post().uri(properties.apiEndpoint(platform()) + "/rest/posts")
                .headers(headers -> headers(context.accessToken(), headers))
                .contentType(MediaType.APPLICATION_JSON).body(post).retrieve().toBodilessEntity();
        String id = response.getHeaders().getFirst("x-restli-id");
        if (id == null || id.isBlank()) {
            throw new SocialPublishingException("LinkedIn did not return a post id for clip " + context.clip().clipIndex());
        }
        return new SocialPublication(id, "https://www.linkedin.com/feed/update/" + id + "/");
    }

    private String upload(SocialPublishContext context, String owner, String title) {
        long size;
        byte[] bytes;
        try {
            size = Files.size(context.clip().source());
            bytes = Files.readAllBytes(context.clip().source());
        } catch (IOException exception) {
            throw new SocialPublishingException("Could not read the clip for LinkedIn publishing", exception);
        }
        Map<String, Object> initialization = Map.of("initializeUploadRequest", Map.of(
                "owner", owner, "fileSizeBytes", size, "uploadCaptions", false, "uploadThumbnail", false));
        String response = restClient.post()
                .uri(properties.apiEndpoint(platform()) + "/rest/videos?action=initializeUpload")
                .headers(headers -> headers(context.accessToken(), headers))
                .contentType(MediaType.APPLICATION_JSON).body(initialization).retrieve().body(String.class);
        JsonNode value = objectMapper.readTree(response).path("value");
        String video = value.path("video").asText();
        String uploadToken = value.path("uploadToken").asText();
        if (video.isBlank() || !value.path("uploadInstructions").isArray()
                || value.path("uploadInstructions").isEmpty()) {
            throw new SocialPublishingException("LinkedIn did not return video upload instructions.");
        }
        List<String> partIds = new ArrayList<>();
        for (JsonNode instruction : value.path("uploadInstructions")) {
            int first = instruction.path("firstByte").asInt();
            int last = instruction.path("lastByte").asInt();
            ResponseEntity<Void> uploaded = restClient.put().uri(instruction.path("uploadUrl").asText())
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .body(Arrays.copyOfRange(bytes, first, Math.min(last + 1, bytes.length)))
                    .retrieve().toBodilessEntity();
            partIds.add(uploaded.getHeaders().getETag());
        }
        restClient.post().uri(properties.apiEndpoint(platform()) + "/rest/videos?action=finalizeUpload")
                .headers(headers -> headers(context.accessToken(), headers))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("finalizeUploadRequest", Map.of("video", video, "uploadToken", uploadToken,
                        "uploadedPartIds", partIds)))
                .retrieve().toBodilessEntity();
        return video;
    }

    private HttpHeaders headers(String accessToken, HttpHeaders headers) {
        headers.setBearerAuth(accessToken);
        headers.set("Linkedin-Version", properties.provider(platform()).version().isBlank() ? "202602"
                : properties.provider(platform()).version());
        headers.set("X-Restli-Protocol-Version", "2.0.0");
        return headers;
    }

    private String commentary(LinkedInVariant variant) {
        String hashtags = String.join(" ", variant.hashtags().stream().map(tag -> "#" + tag).toList());
        return String.join("\n\n", variant.post(), hashtags, variant.callToAction()).strip();
    }
}
