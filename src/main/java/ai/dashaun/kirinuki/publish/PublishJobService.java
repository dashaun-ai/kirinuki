package ai.dashaun.kirinuki.publish;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ai.dashaun.kirinuki.account.CurrentWorkspace;
import ai.dashaun.kirinuki.common.VideoNotFoundException;
import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;
import ai.dashaun.kirinuki.config.KirinukiSocialProperties;
import ai.dashaun.kirinuki.publish.PublishableClipFactory.PreparedClip;
import ai.dashaun.kirinuki.video.Video;
import ai.dashaun.kirinuki.video.VideoRepository;
import tools.jackson.databind.ObjectMapper;

@Service
public class PublishJobService {

    private final PublishJobRepository repository;
    private final SocialConnectionRepository connectionRepository;
    private final PublishableClipFactory clipFactory;
    private final VideoRepository videoRepository;
    private final CurrentWorkspace currentWorkspace;
    private final KirinukiPipelineProperties pipelineProperties;
    private final KirinukiSocialProperties socialProperties;
    private final ObjectMapper objectMapper;
    private final SocialTokenCipher cipher;
    private final Clock clock;

    public PublishJobService(PublishJobRepository repository, SocialConnectionRepository connectionRepository,
            PublishableClipFactory clipFactory, VideoRepository videoRepository, CurrentWorkspace currentWorkspace,
            KirinukiPipelineProperties pipelineProperties, KirinukiSocialProperties socialProperties,
            ObjectMapper objectMapper, SocialTokenCipher cipher, Clock clock) {
        this.repository = repository;
        this.connectionRepository = connectionRepository;
        this.clipFactory = clipFactory;
        this.videoRepository = videoRepository;
        this.currentWorkspace = currentWorkspace;
        this.pipelineProperties = pipelineProperties;
        this.socialProperties = socialProperties;
        this.objectMapper = objectMapper;
        this.cipher = cipher;
        this.clock = clock;
    }

    public List<PublishJobResponse> list(UUID videoId) {
        videoRepository.findByIdAndWorkspaceId(videoId, currentWorkspace.id())
                .orElseThrow(() -> new VideoNotFoundException(videoId));
        return repository.findByVideoIdOrderByCreatedAtDesc(videoId).stream().map(PublishJobResponse::from).toList();
    }

    public Optional<PublishJob> request(UUID videoId, int clipIndex, SocialPlatform platform, Instant scheduledAt) {
        UUID workspaceId = currentWorkspace.id();
        Video video = videoRepository.findByIdAndWorkspaceId(videoId, workspaceId)
                .orElseThrow(() -> new VideoNotFoundException(videoId));
        if (scheduledAt != null && scheduledAt.isBefore(clock.instant())) {
            throw new SocialPublishingException("Choose a future publishing time.");
        }
        SocialConnection connection = connectionRepository.findByWorkspaceIdAndPlatform(workspaceId, platform)
                .orElseThrow(() -> new SocialPublishingException("Connect " + platform.displayName()
                        + " before publishing this clip."));
        PreparedClip prepared = clipFactory.approved(video, clipIndex, publishDirectory(videoId));
        if (!platform.supports(prepared.content())) {
            throw new SocialPublishingException("This clip has no " + platform.displayName()
                    + " metadata. Add or generate it before publishing.");
        }
        Instant now = clock.instant();
        Optional<PublishJob> existing = repository.findByVideoIdAndClipIndexAndPlatform(videoId, clipIndex, platform);
        if (existing.isPresent()) {
            PublishJob job = existing.get();
            if (job.getStatus() == PublishStatus.PUBLISHED || job.getStatus() == PublishStatus.PROCESSING
                    || job.getStatus() == PublishStatus.QUEUED) {
                return Optional.empty();
            }
            reset(job, connection, prepared, scheduledAt, now);
            return Optional.of(repository.saveAndFlush(job));
        }
        return Optional.of(create(video, connection, prepared, scheduledAt, now));
    }

    public List<PublishJob> enqueueAutomatic(Video video, List<PreparedClip> clips) {
        List<SocialConnection> connections = connectionRepository.findByWorkspaceIdAndAutoPublishTrue(video.getWorkspaceId());
        List<PublishJob> jobs = new ArrayList<>();
        Instant now = clock.instant();
        for (SocialConnection connection : connections) {
            for (PreparedClip clip : clips) {
                if (!connection.getPlatform().supports(clip.content())
                        || repository.findByVideoIdAndClipIndexAndPlatform(video.getId(), clip.clip().clipIndex(),
                                connection.getPlatform()).isPresent()) {
                    continue;
                }
                jobs.add(create(video, connection, clip, null, now));
            }
        }
        return jobs;
    }

    public void retry(UUID videoId, UUID jobId) {
        PublishJob job = repository.findByIdAndVideoIdAndWorkspaceId(jobId, videoId, currentWorkspace.id())
                .orElseThrow(() -> new SocialPublishingException("Publication not found."));
        if (job.getStatus() != PublishStatus.FAILED && job.getStatus() != PublishStatus.CANCELLED) {
            return;
        }
        job.setStatus(PublishStatus.QUEUED);
        job.setNextAttemptAt(clock.instant());
        job.setScheduledAt(null);
        job.setAttempts(0);
        job.setLastError(null);
        job.setUpdatedAt(clock.instant());
        repository.save(job);
    }

    public void cancel(UUID videoId, UUID jobId) {
        PublishJob job = repository.findByIdAndVideoIdAndWorkspaceId(jobId, videoId, currentWorkspace.id())
                .orElseThrow(() -> new SocialPublishingException("Publication not found."));
        if (job.getStatus() == PublishStatus.QUEUED) {
            job.setStatus(PublishStatus.CANCELLED);
            job.setUpdatedAt(clock.instant());
            repository.save(job);
        }
    }

    @Transactional
    public boolean claim(UUID jobId) {
        return repository.claim(jobId, clock.instant(), PublishStatus.QUEUED, PublishStatus.PROCESSING) == 1;
    }

    public PublishJob get(UUID jobId) {
        return repository.findById(jobId).orElseThrow(() -> new SocialPublishingException("Publication not found."));
    }

    @Transactional
    public void complete(UUID jobId, SocialPublication publication) {
        repository.findById(jobId).ifPresent(job -> {
            if (job.getStatus() != PublishStatus.PROCESSING) {
                return;
            }
            job.setStatus(PublishStatus.PUBLISHED);
            job.setPostId(publication.postId());
            job.setPostUrl(publication.postUrl());
            job.setLastError(null);
            job.setUpdatedAt(clock.instant());
            repository.save(job);
        });
    }

    @Transactional
    public void fail(UUID jobId, String error, boolean transientFailure) {
        repository.findById(jobId).ifPresent(job -> {
            boolean retry = transientFailure && job.getAttempts() < socialProperties.maxAttempts();
            job.setStatus(retry ? PublishStatus.QUEUED : PublishStatus.FAILED);
            long delay = Math.min(300, 5L * (1L << Math.min(job.getAttempts(), 6)));
            job.setNextAttemptAt(retry ? clock.instant().plusSeconds(delay) : clock.instant());
            job.setLastError(error == null || error.isBlank() ? "The social provider rejected the publication." : error);
            job.setUpdatedAt(clock.instant());
            repository.save(job);
        });
    }

    @Transactional
    public void recoverInterrupted() {
        Instant staleBefore = clock.instant().minusSeconds(15 * 60);
        repository.findByStatusAndUpdatedAtBefore(PublishStatus.PROCESSING, staleBefore).forEach(job -> {
            job.setStatus(PublishStatus.QUEUED);
            job.setNextAttemptAt(clock.instant());
            job.setLastError("Recovered an interrupted publication attempt.");
            job.setUpdatedAt(clock.instant());
            repository.save(job);
        });
    }

    public List<PublishJob> due() {
        return repository.findTop50ByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAtAsc(PublishStatus.QUEUED,
                clock.instant());
    }

    private PublishJob create(Video video, SocialConnection connection, PreparedClip prepared, Instant scheduledAt,
            Instant now) {
        PublishJob job = new PublishJob(UUID.randomUUID(), video.getWorkspaceId(), video.getId(), prepared.clip().clipIndex(),
                connection.getPlatform(), connection.getId(), prepared.clip().source().toString(),
                objectMapper.writeValueAsString(prepared.content()), PublishStatus.QUEUED, scheduledAt,
                scheduledAt == null ? now : scheduledAt, 0, null, null, null, cipher.encrypt(UUID.randomUUID().toString()),
                now, now);
        try {
            return repository.saveAndFlush(job);
        } catch (DataIntegrityViolationException exception) {
            return repository.findByVideoIdAndClipIndexAndPlatform(video.getId(), prepared.clip().clipIndex(),
                    connection.getPlatform()).orElseThrow(() -> exception);
        }
    }

    private void reset(PublishJob job, SocialConnection connection, PreparedClip prepared, Instant scheduledAt,
            Instant now) {
        job.setConnectionId(connection.getId());
        job.setSourcePath(prepared.clip().source().toString());
        job.setContent(objectMapper.writeValueAsString(prepared.content()));
        job.setStatus(PublishStatus.QUEUED);
        job.setScheduledAt(scheduledAt);
        job.setNextAttemptAt(scheduledAt == null ? now : scheduledAt);
        job.setAttempts(0);
        job.setPostId(null);
        job.setPostUrl(null);
        job.setLastError(null);
        job.setMediaToken(cipher.encrypt(UUID.randomUUID().toString()));
        job.setUpdatedAt(now);
    }

    private Path publishDirectory(UUID videoId) {
        return Path.of(pipelineProperties.publish().directory()).resolve(videoId.toString());
    }
}
