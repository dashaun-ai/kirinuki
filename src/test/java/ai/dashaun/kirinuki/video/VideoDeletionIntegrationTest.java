package ai.dashaun.kirinuki.video;

import static ai.dashaun.kirinuki.account.Workspace.LEGACY_WORKSPACE_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ProblemDetail;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import ai.dashaun.kirinuki.AbstractIntegrationTest;
import ai.dashaun.kirinuki.edit.DesignedEdit;
import ai.dashaun.kirinuki.edit.DesignedEditStatus;
import ai.dashaun.kirinuki.editor.ClipProject;
import ai.dashaun.kirinuki.editor.ProjectRenderStatus;
import ai.dashaun.kirinuki.editor.ProjectRevision;
import ai.dashaun.kirinuki.pipeline.Artifacts;
import ai.dashaun.kirinuki.pipeline.PipelineOrchestrator;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.review.ClipReview;
import ai.dashaun.kirinuki.review.ReviewStatus;
import ai.dashaun.kirinuki.storage.StorageService;

class VideoDeletionIntegrationTest extends AbstractIntegrationTest {

    @MockitoBean
    private PipelineOrchestrator pipelineOrchestrator;

    @Autowired
    private StorageService storageService;

    @Test
    void should_delete_video_related_records_and_stored_artifacts() throws Exception {
        Video video = persisted(PipelineStatus.READY_FOR_REVIEW);
        Instant now = Instant.now();
        clipReviewRepository.save(new ClipReview(UUID.randomUUID(), video.getId(), 1, ReviewStatus.PENDING, "{}",
                now, now, null));
        designedEditRepository.save(new DesignedEdit(UUID.randomUUID(), video.getId(), 1, DesignedEditStatus.READY,
                null, null, now, now));
        ClipProject project = clipProjectRepository.save(new ClipProject(UUID.randomUUID(), video.getId(), 1, "{}",
                1, ProjectRenderStatus.READY, null, 1L, null, now, now));
        projectRevisionRepository.save(new ProjectRevision(UUID.randomUUID(), project.getId(), 1, "{}", now));
        Files.writeString(storageService.prepareFor(video.getId().toString(), Artifacts.SOURCE), "source");
        Files.writeString(storageService.prepareFor(video.getId().toString(), "clips/clip-1.mp4"), "clip");

        client.delete().uri("/videos/{videoId}", video.getId())
                .exchange()
                .expectStatus().isNoContent();

        assertThat(videoRepository.existsById(video.getId())).isFalse();
        assertThat(clipReviewRepository.count()).isZero();
        assertThat(designedEditRepository.count()).isZero();
        assertThat(clipProjectRepository.count()).isZero();
        assertThat(projectRevisionRepository.count()).isZero();
        assertThat(storageService.videoDirectory(video.getId().toString())).doesNotExist();
    }

    @Test
    void should_answer_not_found_when_deleting_an_unknown_video() {
        client.delete().uri("/videos/{videoId}", UUID.randomUUID())
                .exchange()
                .expectStatus().isNotFound()
                .expectBody(ProblemDetail.class);
    }

    @Test
    void should_reject_deletion_while_the_pipeline_is_running() {
        Video video = persisted(PipelineStatus.FEATURE_EXTRACTION);
        when(pipelineOrchestrator.isInFlight(video.getId())).thenReturn(true);

        ProblemDetail problem = client.delete().uri("/videos/{videoId}", video.getId())
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectBody(ProblemDetail.class)
                .returnResult()
                .getResponseBody();

        assertThat(problem.getTitle()).isEqualTo("Video is still processing");
        assertThat(videoRepository.existsById(video.getId())).isTrue();
    }

    @Test
    void should_delete_from_the_dashboard_and_return_to_the_library() throws Exception {
        Video video = persisted(PipelineStatus.READY_FOR_REVIEW);
        Path stored = storageService.prepareFor(video.getId().toString(), Artifacts.SOURCE);
        Files.writeString(stored, "source");

        client.post().uri("/videos/{videoId}/delete", video.getId())
                .exchange()
                .expectStatus().is3xxRedirection()
                .expectHeader().value(HttpHeaders.LOCATION,
                        location -> assertThat(java.net.URI.create(location).getPath()).isEqualTo("/studio"));

        assertThat(videoRepository.existsById(video.getId())).isFalse();
        assertThat(stored).doesNotExist();
    }

    private Video persisted(PipelineStatus status) {
        return videoRepository.save(new Video(UUID.randomUUID(), LEGACY_WORKSPACE_ID, "dQw4w9WgXcQ",
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ", "Spring Boot 4 in anger", 840,
                "your_javaguy", status, Instant.now(), null));
    }
}
