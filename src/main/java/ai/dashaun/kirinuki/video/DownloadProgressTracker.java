package ai.dashaun.kirinuki.video;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

@Component
public class DownloadProgressTracker {

    private final Map<UUID, DownloadProgress> progressByVideo = new ConcurrentHashMap<>();

    public void start(UUID videoId) {
        progressByVideo.put(videoId, new DownloadProgress(0, null, null, null, null));
    }

    public void update(UUID videoId, DownloadProgress progress) {
        progressByVideo.put(videoId, progress);
    }

    public DownloadProgress find(UUID videoId) {
        return progressByVideo.get(videoId);
    }

    public void clear(UUID videoId) {
        progressByVideo.remove(videoId);
    }
}
