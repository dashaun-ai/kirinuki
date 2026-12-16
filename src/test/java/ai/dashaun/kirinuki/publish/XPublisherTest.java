package ai.dashaun.kirinuki.publish;

import static ai.dashaun.kirinuki.account.Workspace.LEGACY_WORKSPACE_ID;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import ai.dashaun.kirinuki.config.KirinukiSocialProperties;
import ai.dashaun.kirinuki.content.ClipContent;
import ai.dashaun.kirinuki.content.XVariant;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.video.Video;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class XPublisherTest {

    private final ObjectMapper objectMapper = new JsonMapper();
    private final AtomicReference<String> appended = new AtomicReference<>();
    private final AtomicReference<String> tweet = new AtomicReference<>();
    private HttpServer server;
    private String baseUrl;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        baseUrl = "http://localhost:" + server.getAddress().getPort();
        server.createContext("/2/media/upload/initialize", exchange -> respond(exchange,
                "{\"data\":{\"id\":\"media-id\"}}"));
        server.createContext("/2/media/upload/media-id/append", exchange -> {
            appended.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, "{}");
        });
        server.createContext("/2/media/upload/media-id/finalize", exchange -> respond(exchange,
                "{\"data\":{\"id\":\"media-id\"}}"));
        server.createContext("/2/tweets", exchange -> {
            tweet.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, "{\"data\":{\"id\":\"post-id\"}}");
        });
        server.start();
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void chunks_upload_and_creates_a_post_with_media() throws Exception {
        Path source = tempDir.resolve("clip.mp4");
        Files.write(source, new byte[] { 8, 6, 7, 5 });
        XPublisher publisher = new XPublisher(properties(), RestClient.create(), objectMapper);
        ClipContent content = new ClipContent(1, "summary", List.of(), List.of(),
                List.of(new XVariant("X", "A useful idea", "More", List.of("java"))));
        SocialPublishContext context = new SocialPublishContext(video(),
                new PublishableClip(1, "summary", List.of("X"), source, source), content, "secret", "user", null);

        SocialPublication result = publisher.publish(context);

        String encoded = objectMapper.readTree(appended.get()).path("media").asText();
        assertThat(Base64.getDecoder().decode(encoded)).containsExactly(8, 6, 7, 5);
        assertThat(objectMapper.readTree(tweet.get()).path("media").path("media_ids").get(0).asText())
                .isEqualTo("media-id");
        assertThat(objectMapper.readTree(tweet.get()).path("text").asText()).isEqualTo("A useful idea #java");
        assertThat(result.postUrl()).isEqualTo("https://x.com/i/web/status/post-id");
    }

    private KirinukiSocialProperties properties() {
        return new Binder(new MapConfigurationPropertySource(Map.of("kirinuki.social.x.api-endpoint", baseUrl)))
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
