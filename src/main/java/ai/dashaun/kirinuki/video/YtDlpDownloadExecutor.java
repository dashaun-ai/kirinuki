package ai.dashaun.kirinuki.video;

import java.nio.file.Path;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.common.ExternalToolException;
import ai.dashaun.kirinuki.common.ProcessRunner;
import ai.dashaun.kirinuki.config.KirinukiYtDlpProperties;

@Component
public class YtDlpDownloadExecutor {

    static final String FORMAT = "bestvideo[height<=1080][ext=mp4][vcodec^=avc1]+bestaudio[ext=m4a]/"
            + "best[height<=1080][ext=mp4][vcodec^=avc1]/"
            + "bestvideo[height<=1080][ext=mp4]+bestaudio[ext=m4a]/"
            + "best[height<=1080][ext=mp4]/best[height<=1080]";

    static final String PROGRESS_TEMPLATE = "download:KIRINUKI_PROGRESS|%(progress.downloaded_bytes)s|"
            + "%(progress.total_bytes)s|%(progress.total_bytes_estimate)s|%(progress.speed)s|"
            + "%(progress.eta)s|%(info.format_id)s";

    private final KirinukiYtDlpProperties properties;
    private final ProcessRunner processRunner;

    public YtDlpDownloadExecutor(KirinukiYtDlpProperties properties, ProcessRunner processRunner) {
        this.properties = properties;
        this.processRunner = processRunner;
    }

    @Retryable(value = ExternalToolException.class, maxRetries = 1, delay = 5000)
    public void download(String url, Path target, Consumer<String> outputLines, BooleanSupplier cancellationRequested) {
        processRunner.run(properties.binary(), List.of(properties.binary(),
                "--no-playlist",
                "--newline",
                "--continue",
                "--socket-timeout", "30",
                "--retries", "10",
                "--fragment-retries", "10",
                "--merge-output-format", "mp4",
                "--progress-template", PROGRESS_TEMPLATE,
                "-f", FORMAT,
                "-o", target.toString(),
                url), properties.downloadTimeout(), outputLines, cancellationRequested);
    }
}
