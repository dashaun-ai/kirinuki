package ai.dashaun.kirinuki.publish;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import ai.dashaun.kirinuki.config.KirinukiSocialProperties;
import ai.dashaun.kirinuki.content.ClipContent;
import ai.dashaun.kirinuki.content.XVariant;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class XPublisher implements SocialPublisher {

    private static final int CHUNK_SIZE = 4 * 1024 * 1024;

    private final KirinukiSocialProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @org.springframework.beans.factory.annotation.Autowired
    public XPublisher(KirinukiSocialProperties properties, RestClient.Builder restClientBuilder,
            ObjectMapper objectMapper) {
        this(properties, restClientBuilder.build(), objectMapper);
    }

    XPublisher(KirinukiSocialProperties properties, RestClient restClient, ObjectMapper objectMapper) {
        this.properties = properties;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public SocialPlatform platform() {
        return SocialPlatform.X;
    }

    @Override
    public SocialPublication publish(SocialPublishContext context) {
        XVariant variant = context.content().platforms().stream().filter(XVariant.class::isInstance)
                .map(XVariant.class::cast).findFirst()
                .orElseThrow(() -> new SocialPublishingException("No X content exists for clip "
                        + context.clip().clipIndex() + ". Add X metadata before publishing."));
        String mediaId = upload(context);
        String text = String.join(" ", variant.tweet().strip(),
                String.join(" ", variant.hashtags().stream().map(tag -> "#" + tag).toList())).strip();
        String response = restClient.post().uri(properties.apiEndpoint(platform()) + "/2/tweets")
                .header(HttpHeaders.AUTHORIZATION, bearer(context.accessToken()))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("text", text, "media", Map.of("media_ids", List.of(mediaId))))
                .retrieve().body(String.class);
        String id = objectMapper.readTree(response).path("data").path("id").asText();
        if (id.isBlank()) {
            throw new SocialPublishingException("X did not return a post id for clip " + context.clip().clipIndex());
        }
        return new SocialPublication(id, "https://x.com/i/web/status/" + id);
    }

    private String upload(SocialPublishContext context) {
        long size;
        try {
            size = Files.size(context.clip().source());
        } catch (IOException exception) {
            throw new SocialPublishingException("Could not read the clip for X publishing", exception);
        }
        JsonNode initialized = post(context.accessToken(), "/2/media/upload/initialize", Map.of(
                "media_category", "tweet_video", "media_type", "video/mp4", "total_bytes", size, "shared", false));
        String mediaId = initialized.path("data").path("id").asText();
        if (mediaId.isBlank()) {
            throw new SocialPublishingException("X did not initialize the media upload.");
        }
        try (InputStream input = Files.newInputStream(context.clip().source())) {
            int segment = 0;
            byte[] buffer;
            while ((buffer = input.readNBytes(CHUNK_SIZE)).length > 0) {
                post(context.accessToken(), "/2/media/upload/" + mediaId + "/append", Map.of(
                        "segment_index", segment++, "media", Base64.getEncoder().encodeToString(buffer)));
            }
        } catch (IOException exception) {
            throw new SocialPublishingException("Could not upload the clip to X", exception);
        }
        JsonNode finalized = post(context.accessToken(), "/2/media/upload/" + mediaId + "/finalize", Map.of());
        awaitProcessing(context.accessToken(), mediaId, finalized);
        return mediaId;
    }

    private void awaitProcessing(String accessToken, String mediaId, JsonNode response) {
        JsonNode processing = response.path("data").path("processing_info");
        int checks = 0;
        while (!processing.isMissingNode() && !processing.path("state").asText("succeeded").equals("succeeded")) {
            if (processing.path("state").asText().equals("failed") || ++checks > 120) {
                throw new SocialPublishingException("X could not finish processing the uploaded video.");
            }
            try {
                Thread.sleep(Math.max(1, processing.path("check_after_secs").asLong(1)) * 1000);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new SocialPublishingException("X media processing was interrupted", exception);
            }
            String body = restClient.get().uri(properties.apiEndpoint(platform())
                    + "/2/media/upload?command=STATUS&media_id=" + mediaId)
                    .header(HttpHeaders.AUTHORIZATION, bearer(accessToken)).retrieve().body(String.class);
            processing = objectMapper.readTree(body).path("data").path("processing_info");
        }
    }

    private JsonNode post(String accessToken, String path, Map<String, Object> body) {
        String response = restClient.post().uri(properties.apiEndpoint(platform()) + path)
                .header(HttpHeaders.AUTHORIZATION, bearer(accessToken))
                .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(String.class);
        return response == null || response.isBlank() ? objectMapper.createObjectNode() : objectMapper.readTree(response);
    }

    private String bearer(String accessToken) {
        return "Bearer " + accessToken;
    }
}
