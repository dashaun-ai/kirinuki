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

import ai.dashaun.kirinuki.config.KirinukiSocialProperties;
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
        server.createContext("/v2/post/publish/creator_info/query/", exchange -> respond(exchange,
                "{\"data\":{\"privacy_level_options\":[\"SELF_ONLY\"]}}"));
        server.createContext("/v2/post/publish/video/init/", exchange -> {
            initialization.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            authorization.set(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION));
            respond(exchange, "{\"data\":{\"upload_url\":\"" + baseUrl + "/upload\",\"publish_id\":\"publish-id\"}}");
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
    void queries_creator_settings_initializes_upload_and_returns_publish_id() throws Exception {
        Path source = tempDir.resolve("clip.mp4");
        Files.write(source, new byte[] { 4, 3, 2, 1 });
        TikTokPublisher publisher = new TikTokPublisher(properties(), RestClient.create(), objectMapper);

        SocialPublication result = publisher.publish(context(source));

        assertThat(authorization.get()).isEqualTo("Bearer secret");
        JsonNode request = objectMapper.readTree(initialization.get());
        assertThat(request.path("post_info").path("title").asText()).isEqualTo("Caption\n#java");
        assertThat(request.path("post_info").path("privacy_level").asText()).isEqualTo("SELF_ONLY");
        assertThat(request.path("source_info").path("source").asText()).isEqualTo("FILE_UPLOAD");
        assertThat(request.path("source_info").path("video_size").asLong()).isEqualTo(4);
        assertThat(contentRange.get()).isEqualTo("bytes 0-3/4");
        assertThat(upload.get()).containsExactly(4, 3, 2, 1);
        assertThat(result.postId()).isEqualTo("publish-id");
    }

    private KirinukiSocialProperties properties() {
        return new Binder(new MapConfigurationPropertySource(Map.of(
                "kirinuki.social.tiktok.api-endpoint", baseUrl,
                "kirinuki.social.tiktok.privacy", "SELF_ONLY")))
                .bindOrCreate("kirinuki.social", KirinukiSocialProperties.class);
    }

    private SocialPublishContext context(Path source) {
        PublishableClip clip = new PublishableClip(1, "summary", List.of("TikTok"), source, tempDir.resolve("target.mp4"));
        ClipContent content = new ClipContent(1, "summary", List.of(), List.of(),
                List.of(new TikTokVariant("TikTok", "Caption", "Hook", List.of("java"))));
        return new SocialPublishContext(video(), clip, content, "secret", "open-id", null);
    }

    private Video video() {
        return new Video(UUID.randomUUID(), LEGACY_WORKSPACE_ID, "abc123", "https://example.com", "Test", 10, null,
                PipelineStatus.READY_TO_PUBLISH, Instant.now(), null);
    }

    private void respond(com.sun.net.httpserver.HttpExchange exchange, String body) throws java.io.IOException {
        exchange.getRequestBody().readAllBytes();
        byte[] response = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
        exchange.sendResponseHeaders(200, response.length);
        exchange.getResponseBody().write(response);
        exchange.close();
    }
}
