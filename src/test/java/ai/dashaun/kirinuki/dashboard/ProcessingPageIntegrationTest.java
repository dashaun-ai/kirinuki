package ai.dashaun.kirinuki.dashboard;

import static ai.dashaun.kirinuki.account.Workspace.LEGACY_WORKSPACE_ID;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import ai.dashaun.kirinuki.AbstractIntegrationTest;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.video.DownloadProgress;
import ai.dashaun.kirinuki.video.DownloadProgressTracker;
import ai.dashaun.kirinuki.video.Video;

class ProcessingPageIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private DownloadProgressTracker downloadProgressTracker;

    @Test
    void should_render_live_download_progress_and_cancellation_controls() {
        Video video = videoRepository.save(new Video(UUID.randomUUID(), LEGACY_WORKSPACE_ID, "dQw4w9WgXcQ",
                "https://youtu.be/dQw4w9WgXcQ", "A talk", 840, "your_javaguy", PipelineStatus.DOWNLOADING,
                Instant.now(), null));
        downloadProgressTracker.update(video.getId(), new DownloadProgress(1024, 4096L, 256.0, 12L, "137"));

        String body = client.get().uri("/videos/{videoId}/dashboard", video.getId())
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_HTML)
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertThat(body).contains("Downloading source", "Cancel download", "up to 1080p", "dashboard/cancel");
    }
}
