package ai.dashaun.kirinuki.pipeline.stage;

import static ai.dashaun.kirinuki.account.Workspace.LEGACY_WORKSPACE_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import ai.dashaun.kirinuki.pipeline.Artifacts;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.storage.StorageService;
import ai.dashaun.kirinuki.video.Video;
import ai.dashaun.kirinuki.video.YtDlpClient;

class DownloadStageTest {

    private final StorageService storageService = mock(StorageService.class);
    private final YtDlpClient ytDlpClient = mock(YtDlpClient.class);
    private final DownloadStage stage = new DownloadStage(storageService, ytDlpClient);

    @Test
    void should_download_against_the_video_identity_and_keep_partial_files() {
        UUID videoId = UUID.randomUUID();
        Video video = new Video(videoId, LEGACY_WORKSPACE_ID, "dQw4w9WgXcQ", "https://youtu.be/dQw4w9WgXcQ", "A talk", 840,
                "your_javaguy", PipelineStatus.DOWNLOADING, Instant.now(), null);
        Path target = Path.of("source.part.mp4");
        when(storageService.temporaryFor(videoId.toString(), Artifacts.SOURCE)).thenReturn(target);

        stage.run(video);

        verify(ytDlpClient).download(videoId, video.getSourceUrl(), target);
        assertThat(stage.keepTemporaryOnFailure()).isTrue();
    }

    @Test
    void should_discard_stale_stream_partials_only_after_a_successful_commit() {
        Video video = new Video(UUID.randomUUID(), LEGACY_WORKSPACE_ID, "dQw4w9WgXcQ", "https://youtu.be/dQw4w9WgXcQ", "A talk", 840,
                "your_javaguy", PipelineStatus.DOWNLOADING, Instant.now(), null);

        stage.afterCommit(video);

        verify(storageService).discardTemporaryFamily(video.getId().toString(), Artifacts.SOURCE);
    }
}
