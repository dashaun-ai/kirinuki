package ai.dashaun.kirinuki.publish;

import static ai.dashaun.kirinuki.account.Workspace.LEGACY_WORKSPACE_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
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

import com.sun.net.httpserver.HttpServer;

import ai.dashaun.kirinuki.config.KirinukiSocialProperties;
import ai.dashaun.kirinuki.content.ClipContent;
import ai.dashaun.kirinuki.content.YouTubeVariant;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.video.Video;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class YouTubePublisherTest {

    private final ObjectMapper objectMapper = new JsonMapper();
    private final AtomicReference<String> metadata = new AtomicReference<>();
    private final AtomicReference<byte[]> upload = new AtomicReference<>();
    private final AtomicReference<String> authorization = new AtomicReference<>();

    private HttpServer server;
    private String baseUrl;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        baseUrl = "http://localhost:" + server.getAddress().getPort();
        server.createContext("/upload/youtube/v3/videos", exchange -> {
            metadata.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            authorization.set(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION));
            exchange.getResponseHeaders().add(HttpHeaders.LOCATION, baseUrl + "/session");
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.createContext("/session", exchange -> {
            upload.set(exchange.getRequestBody().readAllBytes());
            byte[] response = "{\"id\":\"video-id\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void initializes_resumable_upload_and_returns_the_post() throws Exception {
        Path source = tempDir.resolve("clip.mp4");
        Files.write(source, new byte[] { 1, 2, 3, 4 });
        YouTubePublisher publisher = new YouTubePublisher(properties(), RestClient.create(), objectMapper);

        SocialPublication result = publisher.publish(context(source, content()));

        assertThat(authorization.get()).isEqualTo("Bearer secret");
        JsonNode request = objectMapper.readTree(metadata.get());
        assertThat(request.path("snippet").path("title").asText()).isEqualTo("Clip title");
        assertThat(request.path("snippet").path("description").asText()).isEqualTo("Clip description");
        assertThat(request.path("snippet").path("tags").get(0).asText()).isEqualTo("spring");
        assertThat(request.path("snippet").path("categoryId").asText()).isEqualTo("28");
        assertThat(request.path("status").path("privacyStatus").asText()).isEqualTo("private");
        assertThat(upload.get()).containsExactly(1, 2, 3, 4);
        assertThat(result.postId()).isEqualTo("video-id");
        assertThat(result.postUrl()).isEqualTo("https://youtu.be/video-id");
    }

    @Test
    void requires_youtube_metadata() throws Exception {
        Path source = tempDir.resolve("clip.mp4");
        Files.writeString(source, "video");
        YouTubePublisher publisher = new YouTubePublisher(properties(), RestClient.create(), objectMapper);

        assertThatThrownBy(() -> publisher.publish(context(source,
                new ClipContent(1, "summary", List.of(), List.of(), List.of()))))
                .isInstanceOf(SocialPublishingException.class).hasMessageContaining("No YouTube content");
        assertThat(metadata.get()).isNull();
    }

    private KirinukiSocialProperties properties() {
        return new Binder(new MapConfigurationPropertySource(Map.of(
                "kirinuki.social.youtube.api-endpoint", baseUrl,
                "kirinuki.social.youtube.privacy", "private",
                "kirinuki.social.youtube.category-id", "28")))
                .bindOrCreate("kirinuki.social", KirinukiSocialProperties.class);
    }

    private SocialPublishContext context(Path source, ClipContent content) {
        PublishableClip clip = new PublishableClip(1, "summary", List.of("YouTube"), source, tempDir.resolve("target.mp4"));
        return new SocialPublishContext(video(), clip, content, "secret", "channel-id", null);
    }

    private ClipContent content() {
        return new ClipContent(1, "summary", List.of(), List.of(),
                List.of(new YouTubeVariant("YouTube", "Clip title", "Clip description", List.of("spring"))));
    }

    private Video video() {
        return new Video(UUID.randomUUID(), LEGACY_WORKSPACE_ID, "abc123", "https://example.com", "Test", 10, null,
                PipelineStatus.READY_TO_PUBLISH, Instant.now(), null);
    }
}
