package ai.dashaun.kirinuki.video;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import ai.dashaun.kirinuki.account.CurrentWorkspace;
import ai.dashaun.kirinuki.common.ArtifactNotFoundException;
import ai.dashaun.kirinuki.common.DuplicateVideoException;
import ai.dashaun.kirinuki.common.InvalidVideoUrlException;
import ai.dashaun.kirinuki.common.ReviewNotReadyException;
import ai.dashaun.kirinuki.common.VideoNotFoundException;
import ai.dashaun.kirinuki.common.VideoNotResumableException;
import ai.dashaun.kirinuki.pipeline.PipelineOrchestrator;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.storage.StorageService;

class VideoServiceTest {

    private static final String URL = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";
    private static final UUID WORKSPACE_ID = UUID.randomUUID();

    private final VideoRepository videoRepository = mock(VideoRepository.class);
    private final YtDlpClient ytDlpClient = mock(YtDlpClient.class);
    private final StorageService storageService = mock(StorageService.class);
    private final ai.dashaun.kirinuki.storage.StorageMonitor storageMonitor =
            mock(ai.dashaun.kirinuki.storage.StorageMonitor.class);
    private final PipelineOrchestrator pipelineOrchestrator = mock(PipelineOrchestrator.class);
    private final DownloadProgressTracker downloadProgressTracker = new DownloadProgressTracker();
    private final CurrentWorkspace currentWorkspace = mock(CurrentWorkspace.class);

    private final VideoService videoService = new VideoService(videoRepository, ytDlpClient, storageService,
            storageMonitor, pipelineOrchestrator, downloadProgressTracker, currentWorkspace);

    @BeforeEach
    void setUp() {
        when(currentWorkspace.id()).thenReturn(WORKSPACE_ID);
    }

    @ParameterizedTest
    @CsvSource({
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ, dQw4w9WgXcQ",
            "https://youtube.com/watch?v=dQw4w9WgXcQ&t=42s, dQw4w9WgXcQ",
            "https://www.youtube.com/watch?list=PL123&v=dQw4w9WgXcQ, dQw4w9WgXcQ",
            "https://www.youtube.com/shorts/dQw4w9WgXcQ, dQw4w9WgXcQ",
            "https://www.youtube.com/embed/dQw4w9WgXcQ, dQw4w9WgXcQ",
            "https://www.youtube.com/live/dQw4w9WgXcQ, dQw4w9WgXcQ",
            "https://youtu.be/dQw4w9WgXcQ, dQw4w9WgXcQ",
            "https://youtu.be/dQw4w9WgXcQ?si=abc, dQw4w9WgXcQ" })
    void should_read_the_video_id_from_every_supported_url_shape(String url, String youtubeId) {
        stubSuccessfulIngest(youtubeId);

        videoService.ingest(url);

        verify(videoRepository).existsByYoutubeIdAndWorkspaceId(youtubeId, WORKSPACE_ID);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://vimeo.com/123456789",
            "https://www.youtube.com/watch?v=tooshort",
            "https://www.youtube.com/@your_javaguy",
            "not a url at all",
            "" })
    void should_reject_a_url_that_is_not_a_youtube_video(String url) {
        assertThatExceptionOfType(InvalidVideoUrlException.class).isThrownBy(() -> videoService.ingest(url));
        verifyNoInteractions(ytDlpClient);
    }

    @Test
    void should_fail_when_the_video_was_already_ingested() {
        when(videoRepository.existsByYoutubeIdAndWorkspaceId("dQw4w9WgXcQ", WORKSPACE_ID)).thenReturn(true);

        assertThatExceptionOfType(DuplicateVideoException.class).isThrownBy(() -> videoService.ingest(URL));
        verifyNoInteractions(ytDlpClient);
        verify(videoRepository, never()).save(any());
    }

    @Test
    void should_reject_ingest_before_calling_yt_dlp_when_storage_is_critical() {
        org.mockito.Mockito.doThrow(new ai.dashaun.kirinuki.common.InsufficientStorageException(100, 1_000))
                .when(storageMonitor).requireIngestCapacity();

        assertThatExceptionOfType(ai.dashaun.kirinuki.common.InsufficientStorageException.class)
                .isThrownBy(() -> videoService.ingest(URL));
        verifyNoInteractions(ytDlpClient);
        verify(videoRepository, never()).save(any());
    }

    @Test
    void should_fail_when_a_concurrent_ingestion_wins_the_unique_constraint() {
        stubSuccessfulIngest("dQw4w9WgXcQ");
        when(videoRepository.existsByYoutubeIdAndWorkspaceId("dQw4w9WgXcQ", WORKSPACE_ID)).thenReturn(false, true);
        when(videoRepository.save(any(Video.class)))
                .thenThrow(new org.springframework.dao.DataIntegrityViolationException("duplicate key"));

        assertThatExceptionOfType(DuplicateVideoException.class).isThrownBy(() -> videoService.ingest(URL));
    }

    @Test
    void should_store_the_metadata_from_yt_dlp_when_a_video_is_ingested() {
        stubSuccessfulIngest("dQw4w9WgXcQ");

        VideoResponse response = videoService.ingest(URL);

        assertThat(response.youtubeId()).isEqualTo("dQw4w9WgXcQ");
        assertThat(response.title()).isEqualTo("Spring Boot 4 in anger");
        assertThat(response.durationSeconds()).isEqualTo(840);
        assertThat(response.uploader()).isEqualTo("your_javaguy");
        assertThat(response.sourceUrl()).isEqualTo(URL);
    }

    @Test
    void should_start_at_downloading_when_a_video_is_ingested() {
        stubSuccessfulIngest("dQw4w9WgXcQ");

        VideoResponse response = videoService.ingest(URL);

        assertThat(response.status()).isEqualTo(PipelineStatus.DOWNLOADING);
        assertThat(response.lastError()).isNull();
    }

    @Test
    void should_hand_the_video_to_the_pipeline_when_it_is_ingested() {
        stubSuccessfulIngest("dQw4w9WgXcQ");

        VideoResponse response = videoService.ingest(URL);

        verify(pipelineOrchestrator).startAsync(response.id());
    }

    @Test
    void should_persist_the_video_before_the_pipeline_starts() {
        stubSuccessfulIngest("dQw4w9WgXcQ");

        videoService.ingest(URL);

        ArgumentCaptor<Video> saved = ArgumentCaptor.forClass(Video.class);
        verify(videoRepository).save(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo(PipelineStatus.DOWNLOADING);
        assertThat(saved.getValue().getWorkspaceId()).isEqualTo(WORKSPACE_ID);
    }

    @Test
    void should_fail_when_looking_up_a_video_that_does_not_exist() {
        UUID videoId = UUID.randomUUID();
        when(videoRepository.findByIdAndWorkspaceId(videoId, WORKSPACE_ID)).thenReturn(Optional.empty());

        assertThatExceptionOfType(VideoNotFoundException.class).isThrownBy(() -> videoService.findById(videoId));
    }

    @Test
    void should_expose_the_last_error_when_a_video_is_looked_up() {
        Video video = video(PipelineStatus.AI_ANALYSIS);
        video.setLastError("model unavailable");
        when(videoRepository.findByIdAndWorkspaceId(video.getId(), WORKSPACE_ID)).thenReturn(Optional.of(video));

        assertThat(videoService.findById(video.getId()).lastError()).isEqualTo("model unavailable");
    }

    @Test
    void should_list_only_the_current_workspaces_videos() {
        Video video = video(PipelineStatus.READY_FOR_REVIEW);
        when(videoRepository.findAllByWorkspaceIdOrderByIngestedAtDesc(WORKSPACE_ID)).thenReturn(List.of(video));

        assertThat(videoService.findAll()).extracting(VideoResponse::id).containsExactly(video.getId());
    }

    @Test
    void should_re_drive_the_pipeline_when_advancing_a_stalled_video() {
        Video video = video(PipelineStatus.AI_ANALYSIS);
        when(videoRepository.findByIdAndWorkspaceId(video.getId(), WORKSPACE_ID)).thenReturn(Optional.of(video));

        videoService.advance(video.getId());

        verify(pipelineOrchestrator).startAsync(video.getId());
    }

    @Test
    void should_fail_when_advancing_a_video_that_is_waiting_on_review() {
        Video video = video(PipelineStatus.READY_FOR_REVIEW);
        when(videoRepository.findByIdAndWorkspaceId(video.getId(), WORKSPACE_ID)).thenReturn(Optional.of(video));

        assertThatExceptionOfType(VideoNotResumableException.class)
                .isThrownBy(() -> videoService.advance(video.getId()));
        verifyNoInteractions(pipelineOrchestrator);
    }

    @Test
    void should_fail_when_advancing_a_published_video() {
        Video video = video(PipelineStatus.PUBLISHED);
        when(videoRepository.findByIdAndWorkspaceId(video.getId(), WORKSPACE_ID)).thenReturn(Optional.of(video));

        assertThatExceptionOfType(VideoNotResumableException.class)
                .isThrownBy(() -> videoService.advance(video.getId()));
    }

    @Test
    void should_expose_live_download_progress() {
        Video video = video(PipelineStatus.DOWNLOADING);
        DownloadProgress progress = new DownloadProgress(1024, 4096L, 256.0, 12L, "137");
        downloadProgressTracker.update(video.getId(), progress);
        when(videoRepository.findByIdAndWorkspaceId(video.getId(), WORKSPACE_ID)).thenReturn(Optional.of(video));

        assertThat(videoService.findById(video.getId()).downloadProgress()).isEqualTo(progress);
    }

    @Test
    void should_cancel_an_active_download() {
        Video video = video(PipelineStatus.DOWNLOADING);
        when(videoRepository.findByIdAndWorkspaceId(video.getId(), WORKSPACE_ID)).thenReturn(Optional.of(video));
        when(pipelineOrchestrator.isInFlight(video.getId())).thenReturn(true);

        videoService.cancelDownload(video.getId());

        verify(ytDlpClient).cancelDownload(video.getId());
    }

    @Test
    void should_reject_cancellation_when_the_download_is_not_active() {
        Video video = video(PipelineStatus.DOWNLOADING);
        when(videoRepository.findByIdAndWorkspaceId(video.getId(), WORKSPACE_ID)).thenReturn(Optional.of(video));

        assertThatExceptionOfType(ai.dashaun.kirinuki.common.VideoNotCancellableException.class)
                .isThrownBy(() -> videoService.cancelDownload(video.getId()));
        verify(ytDlpClient, never()).cancelDownload(any());
    }

    @Test
    void should_move_the_video_to_ready_to_publish_when_review_is_approved() {
        Video video = video(PipelineStatus.READY_FOR_REVIEW);
        when(videoRepository.findByIdAndWorkspaceId(video.getId(), WORKSPACE_ID)).thenReturn(Optional.of(video));

        VideoResponse response = videoService.approveReview(video.getId());

        assertThat(response.status()).isEqualTo(PipelineStatus.READY_TO_PUBLISH);
        verify(videoRepository).save(video);
        verify(pipelineOrchestrator).startAsync(video.getId());
    }

    @Test
    void should_fail_when_approving_a_video_that_is_not_ready_for_review() {
        Video video = video(PipelineStatus.CLIP_RENDERING);
        when(videoRepository.findByIdAndWorkspaceId(video.getId(), WORKSPACE_ID)).thenReturn(Optional.of(video));

        assertThatExceptionOfType(ReviewNotReadyException.class)
                .isThrownBy(() -> videoService.approveReview(video.getId()));
        verify(videoRepository, never()).save(any());
    }

    @Test
    void should_resolve_the_artifact_path_when_the_stage_has_produced_it() {
        UUID videoId = UUID.randomUUID();
        when(videoRepository.existsByIdAndWorkspaceId(videoId, WORKSPACE_ID)).thenReturn(true);
        when(storageService.exists(videoId.toString(), "transcript.json")).thenReturn(true);
        when(storageService.resolve(videoId.toString(), "transcript.json"))
                .thenReturn(Path.of("storage", videoId.toString(), "transcript.json"));

        assertThat(videoService.artifactPath(videoId, "transcript.json"))
                .isEqualTo(Path.of("storage", videoId.toString(), "transcript.json"));
    }

    @Test
    void should_fail_when_the_artifact_has_not_been_produced_yet() {
        UUID videoId = UUID.randomUUID();
        when(videoRepository.existsByIdAndWorkspaceId(videoId, WORKSPACE_ID)).thenReturn(true);
        when(storageService.exists(videoId.toString(), "transcript.json")).thenReturn(false);

        assertThatExceptionOfType(ArtifactNotFoundException.class)
                .isThrownBy(() -> videoService.artifactPath(videoId, "transcript.json"));
    }

    @Test
    void should_fail_when_asking_for_an_artifact_of_an_unknown_video() {
        UUID videoId = UUID.randomUUID();
        when(videoRepository.existsByIdAndWorkspaceId(videoId, WORKSPACE_ID)).thenReturn(false);

        assertThatExceptionOfType(VideoNotFoundException.class)
                .isThrownBy(() -> videoService.artifactPath(videoId, "transcript.json"));
        verify(storageService, never()).exists(anyString(), anyString());
    }

    @Test
    void should_name_the_clip_file_after_its_index() {
        UUID videoId = UUID.randomUUID();
        when(videoRepository.existsByIdAndWorkspaceId(videoId, WORKSPACE_ID)).thenReturn(true);
        when(storageService.exists(videoId.toString(), "clips/clip-3.mp4")).thenReturn(true);
        when(storageService.resolve(videoId.toString(), "clips/clip-3.mp4"))
                .thenReturn(Path.of("storage", videoId.toString(), "clips", "clip-3.mp4"));

        assertThat(videoService.clipPath(videoId, 3).getFileName()).isEqualTo(Path.of("clip-3.mp4"));
    }

    private void stubSuccessfulIngest(String youtubeId) {
        when(videoRepository.existsByYoutubeIdAndWorkspaceId(youtubeId, WORKSPACE_ID)).thenReturn(false);
        when(ytDlpClient.fetchMetadata(anyString()))
                .thenReturn(new YouTubeMetadata(youtubeId, "Spring Boot 4 in anger", 840, "your_javaguy"));
        when(videoRepository.save(any(Video.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private Video video(PipelineStatus status) {
        return new Video(UUID.randomUUID(), WORKSPACE_ID, "dQw4w9WgXcQ", URL, "Spring Boot 4 in anger", 840,
                "your_javaguy", status, Instant.now(), null);
    }
}
