package ai.dashaun.kirinuki.publish;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import ai.dashaun.kirinuki.config.KirinukiSocialProperties;
import ai.dashaun.kirinuki.content.ClipContent;
import ai.dashaun.kirinuki.content.TikTokVariant;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class InstagramPublisher implements SocialPublisher {

    private final KirinukiSocialProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @org.springframework.beans.factory.annotation.Autowired
    public InstagramPublisher(KirinukiSocialProperties properties, RestClient.Builder restClientBuilder,
            ObjectMapper objectMapper) {
        this(properties, restClientBuilder.build(), objectMapper);
    }

    InstagramPublisher(KirinukiSocialProperties properties, RestClient restClient, ObjectMapper objectMapper) {
        this.properties = properties;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public SocialPlatform platform() {
        return SocialPlatform.INSTAGRAM;
    }

    @Override
    public SocialPublication publish(SocialPublishContext context) {
        if (context.mediaUrl() == null || !context.mediaUrl().startsWith("https://")) {
            throw new SocialPublishingException(
                    "Instagram requires APP_BASE_URL to be a public HTTPS URL so Meta can download the clip.");
        }
        TikTokVariant variant = context.content().platforms().stream().filter(TikTokVariant.class::isInstance)
                .filter(item -> item.platform().equalsIgnoreCase("Instagram")
                        || item.platform().equalsIgnoreCase("Reels"))
                .map(TikTokVariant.class::cast).findFirst()
                .orElseThrow(() -> new SocialPublishingException("No Instagram/Reels content exists for clip "
                        + context.clip().clipIndex() + ". Add Instagram metadata before publishing."));
        MultiValueMap<String, String> containerRequest = new LinkedMultiValueMap<>();
        containerRequest.add("media_type", "REELS");
        containerRequest.add("video_url", context.mediaUrl());
        containerRequest.add("caption", caption(variant));
        containerRequest.add("share_to_feed", "true");
        String created = post(context, "/" + context.externalAccountId() + "/media", containerRequest);
        String containerId = objectMapper.readTree(created).path("id").asText();
        if (containerId.isBlank()) {
            throw new SocialPublishingException("Instagram did not create a media container.");
        }
        awaitProcessing(context, containerId);
        MultiValueMap<String, String> publishRequest = new LinkedMultiValueMap<>();
        publishRequest.add("creation_id", containerId);
        String published = post(context, "/" + context.externalAccountId() + "/media_publish", publishRequest);
        String id = objectMapper.readTree(published).path("id").asText();
        if (id.isBlank()) {
            throw new SocialPublishingException("Instagram did not return a published media id.");
        }
        return new SocialPublication(id, null);
    }

    private void awaitProcessing(SocialPublishContext context, String containerId) {
        for (int check = 0; check < 120; check++) {
            String response = restClient.get().uri(properties.apiEndpoint(platform()) + "/" + containerId
                    + "?fields=status_code")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + context.accessToken())
                    .retrieve().body(String.class);
            String status = objectMapper.readTree(response).path("status_code").asText();
            if (status.equals("FINISHED")) {
                return;
            }
            if (status.equals("ERROR")) {
                throw new SocialPublishingException("Instagram could not process the uploaded Reel.");
            }
            try {
                Thread.sleep(2000);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new SocialPublishingException("Instagram media processing was interrupted", exception);
            }
        }
        throw new SocialPublishingException("Instagram did not finish processing the Reel in time.");
    }

    private String post(SocialPublishContext context, String path, MultiValueMap<String, String> body) {
        return restClient.post().uri(properties.apiEndpoint(platform()) + path)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + context.accessToken())
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(body).retrieve().body(String.class);
    }

    private String caption(TikTokVariant variant) {
        String hashtags = String.join(" ", variant.hashtags().stream().map(tag -> "#" + tag).toList());
        return String.join("\n\n", variant.caption(), hashtags).strip();
    }
}
