package ai.dashaun.kirinuki.video;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import ai.dashaun.kirinuki.account.CurrentWorkspace;
import ai.dashaun.kirinuki.common.ArtifactNotFoundException;
import ai.dashaun.kirinuki.common.DuplicateVideoException;
import ai.dashaun.kirinuki.common.InvalidVideoUrlException;
import ai.dashaun.kirinuki.common.ReviewNotReadyException;
import ai.dashaun.kirinuki.common.VideoDeletionInProgressException;
import ai.dashaun.kirinuki.common.VideoNotCancellableException;
import ai.dashaun.kirinuki.common.VideoNotFoundException;
import ai.dashaun.kirinuki.common.VideoNotResumableException;
import ai.dashaun.kirinuki.pipeline.Artifacts;
import ai.dashaun.kirinuki.pipeline.PipelineOrchestrator;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.storage.StorageMonitor;
import ai.dashaun.kirinuki.storage.StorageService;

@Slf4j
@Service
public class VideoService {

    private static final Pattern YOUTUBE_ID = Pattern.compile(
            "(?:youtube\\.com/(?:watch\\?(?:.*&)?v=|shorts/|embed/|live/)|youtu\\.be/)([A-Za-z0-9_-]{11})");

    private final VideoRepository videoRepository;
    private final YtDlpClient ytDlpClient;
    private final StorageService storageService;
    private final StorageMonitor storageMonitor;
    private final PipelineOrchestrator pipelineOrchestrator;
    private final DownloadProgressTracker downloadProgressTracker;
    private final CurrentWorkspace currentWorkspace;

    public VideoService(VideoRepository videoRepository, YtDlpClient ytDlpClient, StorageService storageService,
            StorageMonitor storageMonitor, PipelineOrchestrator pipelineOrchestrator,
            DownloadProgressTracker downloadProgressTracker, CurrentWorkspace currentWorkspace) {
        this.videoRepository = videoRepository;
        this.ytDlpClient = ytDlpClient;
        this.storageService = storageService;
        this.storageMonitor = storageMonitor;
        this.pipelineOrchestrator = pipelineOrchestrator;
        this.downloadProgressTracker = downloadProgressTracker;
        this.currentWorkspace = currentWorkspace;
    }

    public VideoResponse ingest(String url) {
        UUID workspaceId = currentWorkspace.id();
        String youtubeId = extractYoutubeId(url);
        if (videoRepository.existsByYoutubeIdAndWorkspaceId(youtubeId, workspaceId)) {
            throw new DuplicateVideoException(youtubeId);
        }
        storageMonitor.requireIngestCapacity();

        YouTubeMetadata metadata = ytDlpClient.fetchMetadata(url);
        UUID videoId = UUID.randomUUID();

        Video video = new Video(videoId, workspaceId, metadata.youtubeId(), url, metadata.title(),
                metadata.durationSeconds(), metadata.uploader(), PipelineStatus.DOWNLOADING, Instant.now(), null);
        try {
            video = videoRepository.save(video);
        } catch (org.springframework.dao.DataIntegrityViolationException exception) {
            if (videoRepository.existsByYoutubeIdAndWorkspaceId(youtubeId, workspaceId)) {
                throw new DuplicateVideoException(youtubeId);
            }
            throw exception;
        }
        VideoResponse response = toResponse(video);
        pipelineOrchestrator.startAsync(videoId);
        return response;
    }

    public VideoResponse findById(UUID videoId) {
        log.info("Finding video {}", videoId);
        return toResponse(video(videoId));
    }

    public List<VideoResponse> findAll() {
        return videoRepository.findAllByWorkspaceIdOrderByIngestedAtDesc(currentWorkspace.id()).stream()
                .map(this::toResponse)
                .toList();
    }

    public VideoResponse advance(UUID videoId) {
        Video video = video(videoId);
        if (!video.getStatus().isResumable()) {
            throw new VideoNotResumableException(videoId, video.getStatus().name());
        }
        pipelineOrchestrator.startAsync(videoId);
        return toResponse(video);
    }

    public void cancelDownload(UUID videoId) {
        Video video = video(videoId);
        if (video.getStatus() != PipelineStatus.DOWNLOADING || video.getLastError() != null
                || !pipelineOrchestrator.isInFlight(videoId)) {
            throw new VideoNotCancellableException(videoId);
        }
        ytDlpClient.cancelDownload(videoId);
    }

    public VideoResponse approveReview(UUID videoId) {
        Video video = video(videoId);
        if (video.getStatus() != PipelineStatus.READY_FOR_REVIEW) {
            throw new ReviewNotReadyException(videoId, video.getStatus().name());
        }
        video.setStatus(video.getStatus().next());
        videoRepository.save(video);
        pipelineOrchestrator.startAsync(videoId);
        return toResponse(video);
    }

    @Transactional
    public void delete(UUID videoId) {
        Video video = video(videoId);
        if (pipelineOrchestrator.isInFlight(videoId)) {
            throw new VideoDeletionInProgressException(videoId);
        }
        videoRepository.delete(video);
        downloadProgressTracker.clear(videoId);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                deleteStoredData(videoId);
            }
        });
    }

    public Path clipPath(UUID videoId, int index) {
        return artifactPath(videoId, "%s/clip-%d.mp4".formatted(Artifacts.CLIP_DIRECTORY, index));
    }

    public Path artifactPath(UUID videoId, String artifact) {
        if (!videoRepository.existsByIdAndWorkspaceId(videoId, currentWorkspace.id())) {
            throw new VideoNotFoundException(videoId);
        }
        if (!storageService.exists(videoId.toString(), artifact)) {
            throw new ArtifactNotFoundException(videoId, artifact);
        }
        return storageService.resolve(videoId.toString(), artifact);
    }

    private Video video(UUID videoId) {
        return videoRepository.findByIdAndWorkspaceId(videoId, currentWorkspace.id())
                .orElseThrow(() -> new VideoNotFoundException(videoId));
    }

    private void deleteStoredData(UUID videoId) {
        try {
            storageService.deleteVideo(videoId.toString());
        } catch (RuntimeException exception) {
            log.warn("Deleted video {} but could not remove all stored data", videoId, exception);
        }
    }

    private String extractYoutubeId(String url) {
        Matcher matcher = YOUTUBE_ID.matcher(url);
        if (!matcher.find()) {
            throw new InvalidVideoUrlException(url);
        }
        return matcher.group(1);
    }

    private VideoResponse toResponse(Video video) {
        return new VideoResponse(
                video.getId(),
                video.getYoutubeId(),
                video.getSourceUrl(),
                video.getTitle(),
                video.getDurationSeconds(),
                video.getUploader(),
                video.getStatus(),
                video.getIngestedAt(),
                video.getLastError(),
                downloadProgressTracker.find(video.getId()));
    }
}
