package ai.dashaun.kirinuki.publish;

import static ai.dashaun.kirinuki.account.Workspace.LEGACY_WORKSPACE_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.dashaun.kirinuki.common.ClipReviewNotFoundException;
import ai.dashaun.kirinuki.content.ClipContent;
import ai.dashaun.kirinuki.content.YouTubeVariant;
import ai.dashaun.kirinuki.editor.EditorExportService;
import ai.dashaun.kirinuki.pipeline.Artifacts;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.render.Clip;
import ai.dashaun.kirinuki.review.ClipReview;
import ai.dashaun.kirinuki.review.ClipReviewRepository;
import ai.dashaun.kirinuki.review.ReviewStatus;
import ai.dashaun.kirinuki.storage.StorageService;
import ai.dashaun.kirinuki.video.Video;
import tools.jackson.databind.json.JsonMapper;

class PublishableClipFactoryTest {

    @TempDir
    Path tempDir;

    @Test
    void selects_only_the_current_editor_export() throws Exception {
        ClipReviewRepository reviews = mock(ClipReviewRepository.class);
        StorageService storage = mock(StorageService.class);
        EditorExportService exports = mock(EditorExportService.class);
        PublishableClipFactory factory = new PublishableClipFactory(reviews, storage, new JsonMapper(), exports);
        Video video = video();
        Path clips = tempDir.resolve("clips.json");
        Files.writeString(clips, new JsonMapper().writeValueAsString(List.of(
                new Clip(1, 0, 20, 80, "hook", "clip-1.mp4"))));
        Path original = tempDir.resolve("original.mp4");
        Path current = tempDir.resolve("render-3.mp4");
        ClipContent content = new ClipContent(1, "summary", List.of(), List.of(),
                List.of(new YouTubeVariant("YouTube", "title", "description", List.of())));
        when(reviews.findByVideoIdAndClipIndex(video.getId(), 1)).thenReturn(Optional.of(
                new ClipReview(UUID.randomUUID(), video.getId(), 1, ReviewStatus.APPROVED,
                        new JsonMapper().writeValueAsString(content), Instant.now(), Instant.now(), 1L)));
        when(storage.resolve(video.getId().toString(), Artifacts.CLIPS)).thenReturn(clips);
        when(storage.resolve(video.getId().toString(), Artifacts.CLIP_DIRECTORY + "/clip-1.mp4")).thenReturn(original);
        when(exports.currentForPublish(video.getId(), 1)).thenReturn(Optional.of(current));

        PublishableClip prepared = factory.approved(video, 1, tempDir).clip();

        assertThat(prepared.source()).isEqualTo(current);
    }

    @Test
    void rejects_a_clip_that_has_not_been_approved() throws Exception {
        ClipReviewRepository reviews = mock(ClipReviewRepository.class);
        PublishableClipFactory factory = new PublishableClipFactory(reviews, mock(StorageService.class), new JsonMapper(),
                mock(EditorExportService.class));
        Video video = video();
        when(reviews.findByVideoIdAndClipIndex(video.getId(), 1)).thenReturn(Optional.of(
                new ClipReview(UUID.randomUUID(), video.getId(), 1, ReviewStatus.PENDING, "{}", Instant.now(),
                        Instant.now(), 1L)));

        assertThatThrownBy(() -> factory.approved(video, 1, tempDir))
                .isInstanceOf(ClipReviewNotFoundException.class);
    }

    private Video video() {
        return new Video(UUID.randomUUID(), LEGACY_WORKSPACE_ID, "abc123", "https://example.com", "Test", 10, null,
                PipelineStatus.READY_TO_PUBLISH, Instant.now(), null);
    }
}
