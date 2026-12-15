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
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import com.sun.net.httpserver.HttpServer;

import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;
import ai.dashaun.kirinuki.content.ClipContent;
import ai.dashaun.kirinuki.content.TikTokVariant;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.video.Video;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class TikTokPublisherTest {

    private final ObjectMapper objectMapper = new JsonMapper();
    private final AtomicReference<String> initialization = new AtomicReference<>();
    private final AtomicReference<byte[]> upload = new AtomicReference<>();
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicReference<String> contentRange = new AtomicReference<>();

    private HttpServer server;
    private String baseUrl;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        baseUrl = "http://localhost:" + server.getAddress().getPort();
        server.createContext("/publish", exchange -> {
            initialization.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            authorization.set(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION));
            byte[] response = ("{\"data\":{\"upload_url\":\"" + baseUrl + "/upload\"}}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.createContext("/upload", exchange -> {
            upload.set(exchange.getRequestBody().readAllBytes());
            contentRange.set(exchange.getRequestHeaders().getFirst(HttpHeaders.CONTENT_RANGE));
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
    void initializes_file_upload_and_sends_video_bytes() throws Exception {
        Path source = tempDir.resolve("clip.mp4");
        Files.write(source, new byte[] { 4, 3, 2, 1 });
        TikTokPublisher publisher = new TikTokPublisher(properties(true, "secret"), RestClient.create(), objectMapper);

        publisher.publish(video(), clip(source), content());

        assertThat(authorization.get()).isEqualTo("Bearer secret");
        JsonNode request = objectMapper.readTree(initialization.get());
        assertThat(request.path("post_info").path("title").asText()).isEqualTo("Caption\nHook");
        assertThat(request.path("post_info").path("privacy_level").asText()).isEqualTo("SELF_ONLY");
        assertThat(request.path("source_info").path("source").asText()).isEqualTo("FILE_UPLOAD");
        assertThat(request.path("source_info").path("video_size").asLong()).isEqualTo(4);
        assertThat(request.path("source_info").path("total_chunk_count").asInt()).isEqualTo(1);
        assertThat(contentRange.get()).isEqualTo("bytes 0-3/4");
        assertThat(upload.get()).containsExactly(4, 3, 2, 1);
    }

    @Test
    void disabled_or_blank_token_does_not_publish() throws Exception {
        Path source = tempDir.resolve("clip.mp4");
        Files.writeString(source, "video");
        TikTokPublisher disabled = new TikTokPublisher(properties(false, "secret"), RestClient.create(), objectMapper);
        TikTokPublisher blankToken = new TikTokPublisher(properties(true, " "), RestClient.create(), objectMapper);

        disabled.publish(video(), clip(source), content());
        blankToken.publish(video(), clip(source), content());

        assertThat(disabled.enabled()).isFalse();
        assertThat(blankToken.enabled()).isFalse();
        assertThat(initialization.get()).isNull();
        assertThat(upload.get()).isNull();
    }

    private KirinukiPipelineProperties properties(boolean enabled, String token) {
        return new Binder(new MapConfigurationPropertySource(Map.of(
                "kirinuki.pipeline.social.tiktok.enabled", String.valueOf(enabled),
                "kirinuki.pipeline.social.tiktok.access-token", token,
                "kirinuki.pipeline.social.tiktok.endpoint", baseUrl + "/publish")))
                .bindOrCreate("kirinuki.pipeline", KirinukiPipelineProperties.class);
    }

    private PublishableClip clip(Path source) {
        return new PublishableClip(1, "summary", List.of("TikTok"), source, tempDir.resolve("target.mp4"));
    }

    private ClipContent content() {
        return new ClipContent(1, "summary", List.of(), List.of(),
                List.of(new TikTokVariant("TikTok", "Caption", "Hook", List.of())));
    }

    private Video video() {
        return new Video(UUID.randomUUID(), LEGACY_WORKSPACE_ID, "abc123", "https://example.com", "Test", 10, null,
                PipelineStatus.READY_TO_PUBLISH, Instant.now(), null);
    }
}
