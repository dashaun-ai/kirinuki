package ai.dashaun.kirinuki.video;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.common.ProcessCancelledException;
import ai.dashaun.kirinuki.common.ProcessRunner;
import ai.dashaun.kirinuki.common.VideoDownloadException;
import ai.dashaun.kirinuki.config.KirinukiYtDlpProperties;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class YtDlpClient {

    private static final String PROGRESS_PREFIX = "KIRINUKI_PROGRESS|";

    private final KirinukiYtDlpProperties properties;
    private final ObjectMapper objectMapper;
    private final ProcessRunner processRunner;
    private final YtDlpDownloadExecutor downloadExecutor;
    private final DownloadProgressTracker progressTracker;
    private final Set<UUID> cancellationRequests = ConcurrentHashMap.newKeySet();

    public YtDlpClient(KirinukiYtDlpProperties properties, ObjectMapper objectMapper, ProcessRunner processRunner,
            YtDlpDownloadExecutor downloadExecutor, DownloadProgressTracker progressTracker) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.processRunner = processRunner;
        this.downloadExecutor = downloadExecutor;
        this.progressTracker = progressTracker;
    }

    public YouTubeMetadata fetchMetadata(String url) {
        String json = processRunner.run(properties.binary(),
                List.of(properties.binary(), "--dump-json", "--no-playlist", url),
                properties.metadataTimeout());
        try {
            JsonNode metadata = objectMapper.readTree(json);
            return new YouTubeMetadata(
                    metadata.path("id").asString(),
                    metadata.path("title").asString(),
                    metadata.path("duration").asInt(),
                    metadata.path("uploader").asString(null));
        } catch (JacksonException exception) {
            throw new VideoDownloadException("Could not read yt-dlp metadata for " + url, exception);
        }
    }

    public void download(UUID videoId, String url, Path target) {
        cancellationRequests.remove(videoId);
        progressTracker.start(videoId);
        try {
            downloadExecutor.download(url, target, line -> recordProgress(videoId, line),
                    () -> cancellationRequests.contains(videoId));
            progressTracker.clear(videoId);
        } catch (ProcessCancelledException exception) {
            throw new VideoDownloadException("Download cancelled. Partial files were kept; retry to resume.", exception);
        } finally {
            cancellationRequests.remove(videoId);
        }
    }

    public void cancelDownload(UUID videoId) {
        cancellationRequests.add(videoId);
    }

    private void recordProgress(UUID videoId, String line) {
        if (!line.startsWith(PROGRESS_PREFIX)) {
            return;
        }
        String[] fields = line.split("\\|", -1);
        if (fields.length != 7) {
            return;
        }
        Long downloadedBytes = parseLong(fields[1]);
        Long totalBytes = parseLong(fields[2]);
        if (totalBytes == null) {
            totalBytes = parseLong(fields[3]);
        }
        progressTracker.update(videoId, new DownloadProgress(
                downloadedBytes == null ? 0 : downloadedBytes,
                totalBytes,
                parseDouble(fields[4]),
                parseLong(fields[5]),
                missing(fields[6]) ? null : fields[6]));
    }

    private Long parseLong(String value) {
        if (missing(value)) {
            return null;
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private Double parseDouble(String value) {
        if (missing(value)) {
            return null;
        }
        try {
            double parsed = Double.parseDouble(value);
            return Double.isFinite(parsed) ? parsed : null;
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private boolean missing(String value) {
        return value == null || value.isBlank() || value.equalsIgnoreCase("NA")
                || value.equalsIgnoreCase("None") || value.equalsIgnoreCase("unknown");
    }
}
