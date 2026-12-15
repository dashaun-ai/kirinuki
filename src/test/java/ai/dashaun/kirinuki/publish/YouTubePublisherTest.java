package ai.dashaun.kirinuki.publish;

import static ai.dashaun.kirinuki.account.Workspace.LEGACY_WORKSPACE_ID;
import static org.assertj.core.api.Assertions.assertThat;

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
import org.springframework.web.client.RestClient;

import com.sun.net.httpserver.HttpServer;

import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;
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
        server.createContext("/youtube", exchange -> {
            metadata.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            authorization.set(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION));
            exchange.getResponseHeaders().add(HttpHeaders.LOCATION, baseUrl + "/session");
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.createContext("/session", exchange -> {
            upload.set(exchange.getRequestBody().readAllBytes());
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void initializes_resumable_upload_and_sends_video_bytes() throws Exception {
        Path source = tempDir.resolve("clip.mp4");
        Files.write(source, new byte[] { 1, 2, 3, 4 });
        YouTubePublisher publisher = new YouTubePublisher(properties(true, "secret"), RestClient.create());

        publisher.publish(video(), clip(source), content());

        assertThat(authorization.get()).isEqualTo("Bearer secret");
        JsonNode request = objectMapper.readTree(metadata.get());
        assertThat(request.path("snippet").path("title").asText()).isEqualTo("Clip title");
        assertThat(request.path("snippet").path("description").asText()).isEqualTo("Clip description");
        assertThat(request.path("snippet").path("tags").get(0).asText()).isEqualTo("spring");
        assertThat(request.path("snippet").path("categoryId").asText()).isEqualTo("28");
        assertThat(request.path("status").path("privacyStatus").asText()).isEqualTo("private");
        assertThat(request.path("status").path("selfDeclaredMadeForKids").asBoolean()).isFalse();
        assertThat(upload.get()).containsExactly(1, 2, 3, 4);
    }

    @Test
    void disabled_or_blank_token_does_not_publish() throws Exception {
        Path source = tempDir.resolve("clip.mp4");
        Files.writeString(source, "video");
        YouTubePublisher disabled = new YouTubePublisher(properties(false, "secret"), RestClient.create());
        YouTubePublisher blankToken = new YouTubePublisher(properties(true, " "), RestClient.create());

        disabled.publish(video(), clip(source), content());
        blankToken.publish(video(), clip(source), content());

        assertThat(disabled.enabled()).isFalse();
        assertThat(blankToken.enabled()).isFalse();
        assertThat(metadata.get()).isNull();
        assertThat(upload.get()).isNull();
    }

    private KirinukiPipelineProperties properties(boolean enabled, String token) {
        return new Binder(new MapConfigurationPropertySource(Map.of(
                "kirinuki.pipeline.social.youtube.enabled", String.valueOf(enabled),
                "kirinuki.pipeline.social.youtube.access-token", token,
                "kirinuki.pipeline.social.youtube.endpoint",
                baseUrl + "/youtube?uploadType=resumable&part=snippet,status")))
                .bindOrCreate("kirinuki.pipeline", KirinukiPipelineProperties.class);
    }

    private PublishableClip clip(Path source) {
        return new PublishableClip(1, "summary", List.of("YouTube"), source, tempDir.resolve("target.mp4"));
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
