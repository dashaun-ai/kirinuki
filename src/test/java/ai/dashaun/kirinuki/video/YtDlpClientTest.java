package ai.dashaun.kirinuki.video;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.ObjectMapper;

import ai.dashaun.kirinuki.common.ProcessCancelledException;
import ai.dashaun.kirinuki.common.ProcessRunner;
import ai.dashaun.kirinuki.common.VideoDownloadException;
import ai.dashaun.kirinuki.config.KirinukiYtDlpProperties;

class YtDlpClientTest {

    private final YtDlpDownloadExecutor downloadExecutor = mock(YtDlpDownloadExecutor.class);
    private final DownloadProgressTracker progressTracker = mock(DownloadProgressTracker.class);

    private YtDlpClient client;

    @BeforeEach
    void setUp() {
        client = new YtDlpClient(new KirinukiYtDlpProperties("yt-dlp", Duration.ofSeconds(60), Duration.ofHours(2)),
                new ObjectMapper(), mock(ProcessRunner.class), downloadExecutor, progressTracker);
    }

    @Test
    @SuppressWarnings("unchecked")
    void should_parse_structured_progress_from_the_active_stream() {
        UUID videoId = UUID.randomUUID();
        doAnswer(invocation -> {
            Consumer<String> output = invocation.getArgument(2);
            output.accept("[download] ordinary output");
            output.accept("KIRINUKI_PROGRESS|5242880|104857600|NA|262144.5|360|137");
            return null;
        }).when(downloadExecutor).download(eq("url"), eq(Path.of("source.part.mp4")), any(), any());

        client.download(videoId, "url", Path.of("source.part.mp4"));

        ArgumentCaptor<DownloadProgress> progress = ArgumentCaptor.forClass(DownloadProgress.class);
        verify(progressTracker).update(eq(videoId), progress.capture());
        assertThat(progress.getValue()).isEqualTo(new DownloadProgress(5242880, 104857600L, 262144.5, 360L, "137"));
        verify(progressTracker).clear(videoId);
    }

    @Test
    @SuppressWarnings("unchecked")
    void should_use_the_estimated_size_when_the_exact_size_is_unknown() {
        UUID videoId = UUID.randomUUID();
        doAnswer(invocation -> {
            Consumer<String> output = invocation.getArgument(2);
            output.accept("KIRINUKI_PROGRESS|1024|NA|4096|NA|NA|NA");
            return null;
        }).when(downloadExecutor).download(any(), any(), any(), any());

        client.download(videoId, "url", Path.of("source.part.mp4"));

        ArgumentCaptor<DownloadProgress> progress = ArgumentCaptor.forClass(DownloadProgress.class);
        verify(progressTracker).update(eq(videoId), progress.capture());
        assertThat(progress.getValue()).isEqualTo(new DownloadProgress(1024, 4096L, null, null, null));
    }

    @Test
    @SuppressWarnings("unchecked")
    void should_cancel_an_active_attempt_without_restarting_it() {
        UUID videoId = UUID.randomUUID();
        doAnswer(invocation -> {
            BooleanSupplier cancellation = invocation.getArgument(3);
            client.cancelDownload(videoId);
            assertThat(cancellation.getAsBoolean()).isTrue();
            throw new ProcessCancelledException("yt-dlp");
        }).when(downloadExecutor).download(any(), any(), any(), any());

        assertThatExceptionOfType(VideoDownloadException.class)
                .isThrownBy(() -> client.download(videoId, "url", Path.of("source.part.mp4")))
                .withMessageContaining("Partial files were kept");
        verify(downloadExecutor).download(any(), any(), any(), any());
        verify(progressTracker, never()).clear(videoId);
    }

    @Test
    void should_clear_a_previous_cancellation_when_a_download_is_retried() {
        UUID videoId = UUID.randomUUID();
        client.cancelDownload(videoId);

        client.download(videoId, "url", Path.of("source.part.mp4"));

        verify(progressTracker).clear(videoId);
    }
}
