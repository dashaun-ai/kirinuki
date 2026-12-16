package ai.dashaun.kirinuki.publish;

import static ai.dashaun.kirinuki.account.Workspace.LEGACY_WORKSPACE_ID;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import ai.dashaun.kirinuki.AbstractIntegrationTest;
import ai.dashaun.kirinuki.content.ClipContent;
import ai.dashaun.kirinuki.content.YouTubeVariant;
import ai.dashaun.kirinuki.pipeline.Artifacts;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.render.Clip;
import ai.dashaun.kirinuki.review.ClipReview;
import ai.dashaun.kirinuki.review.ReviewStatus;
import ai.dashaun.kirinuki.storage.StorageService;
import ai.dashaun.kirinuki.video.Video;
import tools.jackson.databind.json.JsonMapper;

class SocialPublishingIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private SocialConnectionRepository connectionRepository;
    @Autowired
    private PublishJobRepository jobRepository;
    @Autowired
    private SocialTokenCipher cipher;
    @Autowired
    private StorageService storageService;

    private final JsonMapper objectMapper = new JsonMapper();

    @Test
    void schedules_an_approved_clip_once_and_preserves_workspace_isolation() throws Exception {
        Video video = video();
        connect(video.getWorkspaceId(), SocialPlatform.YOUTUBE);
        Map<String, Object> request = Map.of("platform", "YOUTUBE", "scheduledAt", "2099-01-01T12:00:00Z");

        client.post().uri("/videos/{id}/publications/1", video.getId()).contentType(MediaType.APPLICATION_JSON)
                .body(request).exchange().expectStatus().isAccepted();
        client.post().uri("/videos/{id}/publications/1", video.getId()).contentType(MediaType.APPLICATION_JSON)
                .body(request).exchange().expectStatus().isAccepted();

        List<PublishJob> jobs = jobRepository.findByVideoIdOrderByCreatedAtDesc(video.getId());
        assertThat(jobs).hasSize(1);
        assertThat(jobs.getFirst().getStatus()).isEqualTo(PublishStatus.QUEUED);
        assertThat(jobs.getFirst().getScheduledAt()).isEqualTo(Instant.parse("2099-01-01T12:00:00Z"));
        assertThat(jobs.getFirst().getSourcePath()).endsWith("clip-1.mp4");
        assertThat(jobs.getFirst().getContent()).doesNotContain("secret");

        registerAccount("other@example.com", TEST_PASSWORD, "Other workspace");
        clientFor("other@example.com", TEST_PASSWORD).get().uri("/videos/{id}/publications", video.getId())
                .exchange().expectStatus().isNotFound();
    }

    @Test
    void disconnect_keeps_publication_history_but_prevents_reuse_of_credentials() throws Exception {
        Video video = video();
        SocialConnection connection = connect(video.getWorkspaceId(), SocialPlatform.YOUTUBE);
        client.post().uri("/videos/{id}/publications/1", video.getId()).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("platform", "YOUTUBE", "scheduledAt", "2099-01-01T12:00:00Z"))
                .exchange().expectStatus().isAccepted();

        client.post().uri("/connections/social/youtube/disconnect").exchange().expectStatus().is3xxRedirection();

        assertThat(connectionRepository.findById(connection.getId())).isEmpty();
        PublishJob job = jobRepository.findByVideoIdOrderByCreatedAtDesc(video.getId()).getFirst();
        assertThat(job.getConnectionId()).isNull();
        assertThat(job.getStatus()).isEqualTo(PublishStatus.QUEUED);
    }

    @Test
    void dashboard_receives_social_connections_and_publication_history() throws Exception {
        Video video = video();
        connect(video.getWorkspaceId(), SocialPlatform.YOUTUBE);

        client.get().uri("/videos/{id}/dashboard", video.getId()).exchange().expectStatus().isOk()
                .expectBody(String.class).value(body -> {
                    assertThat(body).contains("Social publishing", "SOCIAL_CONNECTIONS", "INITIAL_PUBLICATIONS");
                    assertThat(body).contains("Test channel");
                    assertThat(body).contains("const SOCIAL_CONNECTIONS = [{");
                });
    }

    @Test
    void connections_page_is_available_to_an_authenticated_workspace() {
        client.get().uri("/connections/social").exchange().expectStatus().isOk()
                .expectBody(String.class).value(body -> {
                    assertThat(body).contains("YouTube", "TikTok", "LinkedIn", "Instagram", "X");
                    assertThat(body).contains("Nothing posts until you approve");
                });
    }

    private SocialConnection connect(UUID workspaceId, SocialPlatform platform) {
        Instant now = Instant.now();
        return connectionRepository.save(new SocialConnection(UUID.randomUUID(), workspaceId, platform, "external-id",
                "Test channel", cipher.encrypt("secret"), cipher.encrypt("refresh"), now.plusSeconds(3600), "scope",
                false, now, now));
    }

    private Video video() throws Exception {
        UUID id = UUID.randomUUID();
        Video video = new Video(id, LEGACY_WORKSPACE_ID, id.toString().substring(0, 11), "https://youtube.com/watch?v=" + id,
                "Source", 60, "Creator", PipelineStatus.READY_TO_PUBLISH, Instant.now(), null);
        videoRepository.save(video);
        ClipContent content = new ClipContent(1, "Summary", List.of(), List.of(),
                List.of(new YouTubeVariant("YouTube", "Title", "Description", List.of("java"))));
        clipReviewRepository.save(new ClipReview(UUID.randomUUID(), id, 1, ReviewStatus.APPROVED,
                objectMapper.writeValueAsString(content), Instant.now(), Instant.now(), null));
        Path clips = storageService.prepareFor(id.toString(), Artifacts.CLIPS);
        Files.writeString(clips, objectMapper.writeValueAsString(List.of(
                new Clip(1, 0, 20, 80, "hook", "clip-1.mp4"))));
        Path source = storageService.prepareFor(id.toString(), Artifacts.CLIP_DIRECTORY + "/clip-1.mp4");
        Files.writeString(source, "video");
        return video;
    }
}
