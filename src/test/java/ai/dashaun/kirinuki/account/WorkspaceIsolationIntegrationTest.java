package ai.dashaun.kirinuki.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import ai.dashaun.kirinuki.AbstractIntegrationTest;
import ai.dashaun.kirinuki.pipeline.PipelineOrchestrator;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.video.Video;
import ai.dashaun.kirinuki.video.YtDlpClient;
import ai.dashaun.kirinuki.video.YouTubeMetadata;

class WorkspaceIsolationIntegrationTest extends AbstractIntegrationTest {

    private static final String OTHER_PASSWORD = "another-password-42";

    @MockitoBean
    private YtDlpClient ytDlpClient;

    @MockitoBean
    private PipelineOrchestrator pipelineOrchestrator;

    @BeforeEach
    void stubMetadata() {
        when(ytDlpClient.fetchMetadata(anyString()))
                .thenReturn(new YouTubeMetadata("dQw4w9WgXcQ", "Shared source", 840, "creator"));
    }

    @Test
    void should_hide_videos_artifacts_reviews_edits_and_projects_from_other_workspaces() {
        AccountRegistration other = registerAccount("other@example.com", OTHER_PASSWORD, "Other workspace");
        Video video = persisted(other.workspaceId(), "Other workspace video");

        client.get().uri("/videos/{id}", video.getId()).exchange().expectStatus().isNotFound();
        client.get().uri("/videos/{id}/source", video.getId()).exchange().expectStatus().isNotFound();
        client.get().uri("/videos/{id}/review", video.getId()).exchange().expectStatus().isNotFound();
        client.get().uri("/videos/{id}/clips/1/designed", video.getId()).exchange().expectStatus().isNotFound();
        client.get().uri("/videos/{id}/clips/1/editor/project", video.getId()).exchange().expectStatus().isNotFound();
        client.get().uri("/videos/{id}/clips/1/editor", video.getId()).exchange().expectStatus().isNotFound();

        clientFor("other@example.com", OTHER_PASSWORD)
                .get().uri("/videos/{id}", video.getId())
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    void should_render_only_the_current_workspaces_library() {
        AccountRegistration other = registerAccount("other@example.com", OTHER_PASSWORD, "Other workspace");
        persisted(Workspace.LEGACY_WORKSPACE_ID, "First workspace video");
        persisted(other.workspaceId(), "Private other workspace video");

        String firstLibrary = client.get().uri("/studio")
                .exchange().expectStatus().isOk()
                .expectBody(String.class).returnResult().getResponseBody();
        String otherLibrary = clientFor("other@example.com", OTHER_PASSWORD).get().uri("/studio")
                .exchange().expectStatus().isOk()
                .expectBody(String.class).returnResult().getResponseBody();

        assertThat(firstLibrary).contains("First workspace video").doesNotContain("Private other workspace video");
        assertThat(otherLibrary).contains("Private other workspace video").doesNotContain("First workspace video");
    }

    @Test
    void should_allow_different_workspaces_to_ingest_the_same_youtube_video() {
        registerAccount("other@example.com", OTHER_PASSWORD, "Other workspace");
        String body = "{\"url\":\"https://youtu.be/dQw4w9WgXcQ\"}";

        UUID first = client.post().uri("/videos")
                .contentType(MediaType.APPLICATION_JSON).body(body)
                .exchange().expectStatus().isAccepted()
                .expectBody(VideoResponseView.class).returnResult().getResponseBody().id();
        UUID second = clientFor("other@example.com", OTHER_PASSWORD).post().uri("/videos")
                .contentType(MediaType.APPLICATION_JSON).body(body)
                .exchange().expectStatus().isAccepted()
                .expectBody(VideoResponseView.class).returnResult().getResponseBody().id();

        assertThat(first).isNotEqualTo(second);
        assertThat(videoRepository.findById(first)).get().extracting(Video::getWorkspaceId)
                .isEqualTo(Workspace.LEGACY_WORKSPACE_ID);
        assertThat(videoRepository.findById(second)).get().extracting(Video::getWorkspaceId)
                .isNotEqualTo(Workspace.LEGACY_WORKSPACE_ID);
    }

    private Video persisted(UUID workspaceId, String title) {
        return videoRepository.save(new Video(UUID.randomUUID(), workspaceId, UUID.randomUUID().toString().substring(0, 11),
                "https://youtu.be/dQw4w9WgXcQ", title, 840, "creator", PipelineStatus.READY_FOR_REVIEW,
                Instant.now(), null));
    }

    private record VideoResponseView(UUID id) {
    }
}
