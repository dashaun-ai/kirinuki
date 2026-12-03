package ai.dashaun.kirinuki.video;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.resilience.annotation.Retryable;

import ai.dashaun.kirinuki.common.ExternalToolException;
import ai.dashaun.kirinuki.common.ProcessRunner;
import ai.dashaun.kirinuki.config.KirinukiYtDlpProperties;

class YtDlpDownloadExecutorTest {

    private final ProcessRunner processRunner = mock(ProcessRunner.class);
    private final KirinukiYtDlpProperties properties =
            new KirinukiYtDlpProperties("yt-dlp", Duration.ofSeconds(60), Duration.ofHours(2));
    private final YtDlpDownloadExecutor executor = new YtDlpDownloadExecutor(properties, processRunner);

    @Test
    void should_cap_resolution_prefer_h264_and_resume_partial_files() {
        Consumer<String> output = line -> {
        };
        BooleanSupplier cancellation = () -> false;

        executor.download("url", Path.of("source.part.mp4"), output, cancellation);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> command = ArgumentCaptor.forClass(List.class);
        verify(processRunner).run(eq("yt-dlp"), command.capture(), eq(Duration.ofHours(2)), eq(output), eq(cancellation));
        assertThat(command.getValue())
                .contains("--continue", "--newline", "--socket-timeout", "--retries", "--fragment-retries")
                .contains(YtDlpDownloadExecutor.PROGRESS_TEMPLATE)
                .doesNotContain("--force-overwrites", "--no-progress");
        assertThat(YtDlpDownloadExecutor.FORMAT)
                .contains("height<=1080")
                .contains("vcodec^=avc1")
                .contains("best[height<=1080]");
    }

    @Test
    void should_retry_only_external_tool_failures_once() throws NoSuchMethodException {
        Retryable retryable = YtDlpDownloadExecutor.class
                .getMethod("download", String.class, Path.class, Consumer.class, BooleanSupplier.class)
                .getAnnotation(Retryable.class);

        assertThat(retryable).isNotNull();
        assertThat(retryable.value()).containsExactly(ExternalToolException.class);
        assertThat(retryable.maxRetries()).isEqualTo(1);
    }
}
