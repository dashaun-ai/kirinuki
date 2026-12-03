package ai.dashaun.kirinuki.video;

public record DownloadProgress(
        long downloadedBytes,
        Long totalBytes,
        Double speedBytesPerSecond,
        Long etaSeconds,
        String activeStream) {
}
