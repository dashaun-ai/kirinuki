package ai.dashaun.kirinuki.publish;

import static ai.dashaun.kirinuki.account.Workspace.LEGACY_WORKSPACE_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import ai.dashaun.kirinuki.config.KirinukiSocialProperties;
import ai.dashaun.kirinuki.content.ClipContent;
import ai.dashaun.kirinuki.content.TikTokVariant;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.video.Video;
import tools.jackson.databind.json.JsonMapper;

class InstagramPublisherTest {

    private final AtomicReference<String> container = new AtomicReference<>();
    private HttpServer server;
    private String baseUrl;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        baseUrl = "http://localhost:" + server.getAddress().getPort();
        server.createContext("/account/media", exchange -> {
            container.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, "{\"id\":\"container-id\"}");
        });
        server.createContext("/container-id", exchange -> respond(exchange, "{\"status_code\":\"FINISHED\"}"));
        server.createContext("/account/media_publish", exchange -> respond(exchange, "{\"id\":\"media-id\"}"));
        server.start();
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void creates_processes_and_publishes_a_reel() {
        InstagramPublisher publisher = new InstagramPublisher(properties(), RestClient.create(), new JsonMapper());

        SocialPublication result = publisher.publish(context("https://clips.example.com/public/media/job/token"));

        assertThat(container.get()).contains("media_type=REELS", "share_to_feed=true");
        assertThat(container.get()).contains("video_url=https%3A%2F%2Fclips.example.com%2Fpublic%2Fmedia%2Fjob%2Ftoken");
        assertThat(result.postId()).isEqualTo("media-id");
    }

    @Test
    void requires_a_public_https_media_url() {
        InstagramPublisher publisher = new InstagramPublisher(properties(), RestClient.create(), new JsonMapper());

        assertThatThrownBy(() -> publisher.publish(context("http://localhost:8080/public/media/job/token")))
                .isInstanceOf(SocialPublishingException.class).hasMessageContaining("public HTTPS");
        assertThat(container.get()).isNull();
    }

    private SocialPublishContext context(String mediaUrl) {
        ClipContent content = new ClipContent(1, "summary", List.of(), List.of(),
                List.of(new TikTokVariant("Instagram", "Reel caption", "Hook", List.of("java"))));
        PublishableClip clip = new PublishableClip(1, "summary", List.of("Instagram"), Path.of("clip.mp4"),
                Path.of("clip.mp4"));
        return new SocialPublishContext(video(), clip, content, "secret", "account", mediaUrl);
    }

    private KirinukiSocialProperties properties() {
        return new Binder(new MapConfigurationPropertySource(Map.of("kirinuki.social.instagram.api-endpoint", baseUrl)))
                .bindOrCreate("kirinuki.social", KirinukiSocialProperties.class);
    }

    private Video video() {
        return new Video(UUID.randomUUID(), LEGACY_WORKSPACE_ID, "abc123", "https://example.com", "Test", 10, null,
                PipelineStatus.READY_TO_PUBLISH, Instant.now(), null);
    }

    private void respond(HttpExchange exchange, String body) throws java.io.IOException {
        exchange.getRequestBody().readAllBytes();
        byte[] response = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
        exchange.sendResponseHeaders(200, response.length);
        exchange.getResponseBody().write(response);
        exchange.close();
    }
}
