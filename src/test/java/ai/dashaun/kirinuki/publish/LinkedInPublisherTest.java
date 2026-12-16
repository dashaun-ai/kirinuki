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

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import ai.dashaun.kirinuki.config.KirinukiSocialProperties;
import ai.dashaun.kirinuki.content.ClipContent;
import ai.dashaun.kirinuki.content.LinkedInVariant;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.video.Video;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class LinkedInPublisherTest {

    private final ObjectMapper objectMapper = new JsonMapper();
    private final AtomicReference<String> post = new AtomicReference<>();
    private final AtomicReference<String> finalize = new AtomicReference<>();
    private final AtomicReference<String> version = new AtomicReference<>();

    private HttpServer server;
    private String baseUrl;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        baseUrl = "http://localhost:" + server.getAddress().getPort();
        server.createContext("/rest/videos", exchange -> {
            if (exchange.getRequestURI().getQuery().equals("action=finalizeUpload")) {
                finalize.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                respond(exchange, "");
                return;
            }
            version.set(exchange.getRequestHeaders().getFirst("Linkedin-Version"));
            respond(exchange, "{\"value\":{\"video\":\"urn:li:video:123\",\"uploadToken\":\"token\","
                    + "\"uploadInstructions\":[{\"firstByte\":0,\"lastByte\":3,\"uploadUrl\":\"" + baseUrl + "/upload\"}]}}");
        });
        server.createContext("/upload", exchange -> {
            assertThat(exchange.getRequestBody().readAllBytes()).containsExactly(1, 2, 3, 4);
            exchange.getResponseHeaders().add(HttpHeaders.ETAG, "\"part-1\"");
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.createContext("/rest/posts", exchange -> {
            post.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.getRequestBody().readAllBytes();
            exchange.getResponseHeaders().add("x-restli-id", "urn:li:share:456");
            exchange.sendResponseHeaders(201, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void uploads_finalizes_and_creates_a_video_post() throws Exception {
        Path source = tempDir.resolve("clip.mp4");
        Files.write(source, new byte[] { 1, 2, 3, 4 });
        LinkedInPublisher publisher = new LinkedInPublisher(properties(), RestClient.create(), objectMapper);
        ClipContent content = new ClipContent(1, "summary", List.of(), List.of(), List.of(
                new LinkedInVariant("LinkedIn", "Post body", "Video title", List.of("java"), "Join us")));
        SocialPublishContext context = new SocialPublishContext(video(),
                new PublishableClip(1, "summary", List.of("LinkedIn"), source, source), content, "secret", "member", null);

        SocialPublication result = publisher.publish(context);

        JsonNode request = objectMapper.readTree(post.get());
        assertThat(request.path("author").asText()).isEqualTo("urn:li:person:member");
        assertThat(request.path("commentary").asText()).contains("Post body", "#java", "Join us");
        assertThat(request.path("content").path("media").path("id").asText()).isEqualTo("urn:li:video:123");
        assertThat(objectMapper.readTree(finalize.get()).path("finalizeUploadRequest").path("uploadedPartIds").get(0)
                .asText()).isEqualTo("\"part-1\"");
        assertThat(version.get()).isEqualTo("202602");
        assertThat(result.postId()).isEqualTo("urn:li:share:456");
        assertThat(result.postUrl()).contains("urn:li:share:456");
    }

    private KirinukiSocialProperties properties() {
        return new Binder(new MapConfigurationPropertySource(Map.of(
                "kirinuki.social.linkedin.api-endpoint", baseUrl,
                "kirinuki.social.linkedin.version", "202602")))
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
        exchange.sendResponseHeaders(200, response.length == 0 ? -1 : response.length);
        if (response.length > 0) exchange.getResponseBody().write(response);
        exchange.close();
    }
}
