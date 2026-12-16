package ai.dashaun.kirinuki.publish;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

import ai.dashaun.kirinuki.common.KirinukiException;
import ai.dashaun.kirinuki.config.KirinukiSocialProperties;
import ai.dashaun.kirinuki.content.ClipContent;
import ai.dashaun.kirinuki.publish.PublishableClipFactory.PreparedClip;
import ai.dashaun.kirinuki.video.Video;
import ai.dashaun.kirinuki.video.VideoRepository;
import tools.jackson.databind.ObjectMapper;

@Service
public class SocialPostService {

    private static final Logger log = LoggerFactory.getLogger(SocialPostService.class);
    private static final int MAX_ERROR_LENGTH = 1024;

    private final PublishJobService jobs;
    private final SocialConnectionRepository connectionRepository;
    private final SocialConnectionService connectionService;
    private final VideoRepository videoRepository;
    private final ObjectMapper objectMapper;
    private final SocialTokenCipher cipher;
    private final KirinukiSocialProperties properties;
    private final Map<SocialPlatform, SocialPublisher> publishers;
    private final Set<UUID> inFlight = ConcurrentHashMap.newKeySet();

    public SocialPostService(PublishJobService jobs, SocialConnectionRepository connectionRepository,
            SocialConnectionService connectionService, VideoRepository videoRepository, ObjectMapper objectMapper,
            SocialTokenCipher cipher, KirinukiSocialProperties properties, List<SocialPublisher> publishers) {
        this.jobs = jobs;
        this.connectionRepository = connectionRepository;
        this.connectionService = connectionService;
        this.videoRepository = videoRepository;
        this.objectMapper = objectMapper;
        this.cipher = cipher;
        this.properties = properties;
        this.publishers = new EnumMap<>(SocialPlatform.class);
        publishers.forEach(publisher -> this.publishers.put(publisher.platform(), publisher));
    }

    public List<PublishJobResponse> list(UUID videoId) {
        return jobs.list(videoId);
    }

    public void request(UUID videoId, int clipIndex, SocialPlatform platform, Instant scheduledAt) {
        jobs.request(videoId, clipIndex, platform, scheduledAt).ifPresent(job -> {
            if (scheduledAt == null) {
                trigger(job.getId());
            }
        });
    }

    public List<PublishJob> automatic(Video video, List<PreparedClip> clips) {
        List<PublishJob> queued = jobs.enqueueAutomatic(video, clips);
        queued.forEach(job -> trigger(job.getId()));
        return queued;
    }

    public void retry(UUID videoId, UUID jobId) {
        jobs.retry(videoId, jobId);
        trigger(jobId);
    }

    public void cancel(UUID videoId, UUID jobId) {
        jobs.cancel(videoId, jobId);
    }

    @Scheduled(fixedDelayString = "${kirinuki.social.poll-interval:15s}",
            initialDelayString = "${kirinuki.social.poll-interval:15s}")
    public void processDue() {
        jobs.recoverInterrupted();
        jobs.due().forEach(job -> trigger(job.getId()));
    }

    public void trigger(UUID jobId) {
        if (!inFlight.add(jobId)) {
            return;
        }
        Thread.ofVirtual().name("social-publish-" + jobId).start(() -> {
            try {
                process(jobId);
            } finally {
                inFlight.remove(jobId);
            }
        });
    }

    void process(UUID jobId) {
        if (!jobs.claim(jobId)) {
            return;
        }
        PublishJob job = jobs.get(jobId);
        try {
            Video video = videoRepository.findById(job.getVideoId())
                    .orElseThrow(() -> new SocialPublishingException("The source video no longer exists."));
            SocialConnection connection = java.util.Optional.ofNullable(job.getConnectionId())
                    .flatMap(connectionRepository::findById)
                    .filter(item -> item.getWorkspaceId().equals(job.getWorkspaceId())
                            && item.getPlatform() == job.getPlatform())
                    .orElseThrow(() -> new SocialPublishingException("Reconnect "
                            + job.getPlatform().displayName() + " before retrying this publication."));
            Path source = Path.of(job.getSourcePath());
            if (!Files.isRegularFile(source)) {
                throw new SocialPublishingException("The rendered clip is missing. Render it again before publishing.");
            }
            ClipContent content = objectMapper.readValue(job.getContent(), ClipContent.class);
            PublishableClip clip = new PublishableClip(job.getClipIndex(), content.summary(),
                    content.platforms().stream().map(item -> item.platform()).toList(), source, source);
            String mediaUrl = job.getPlatform() == SocialPlatform.INSTAGRAM
                    ? properties.baseUrl().replaceAll("/$", "") + "/public/media/" + job.getId() + "/"
                            + cipher.decrypt(job.getMediaToken())
                    : null;
            SocialPublisher publisher = publishers.get(job.getPlatform());
            if (publisher == null) {
                throw new SocialPublishingException(job.getPlatform().displayName() + " publishing is unavailable.");
            }
            String accessToken = connectionService.accessToken(connection.getId());
            SocialPublication publication = publisher.publish(new SocialPublishContext(video, clip, content, accessToken,
                    connection.getExternalAccountId(), mediaUrl));
            jobs.complete(jobId, publication);
            log.info("Published video {} clip {} to {}", job.getVideoId(), job.getClipIndex(), job.getPlatform());
        } catch (RuntimeException exception) {
            String error = safeError(exception);
            jobs.fail(jobId, error, transientFailure(exception));
            log.warn("Social publication {} to {} failed: {}", jobId, job.getPlatform(), error);
        }
    }

    private boolean transientFailure(RuntimeException exception) {
        if (exception instanceof ResourceAccessException) {
            return true;
        }
        if (exception instanceof RestClientResponseException response) {
            return response.getStatusCode().value() == 429 || response.getStatusCode().is5xxServerError();
        }
        return false;
    }

    private String safeError(RuntimeException exception) {
        String message = switch (exception) {
            case RestClientResponseException response -> "The provider returned HTTP " + response.getStatusCode().value()
                    + ". Check the connection, permissions and clip constraints.";
            case ResourceAccessException ignored -> "The social provider could not be reached. Kirinuki will retry.";
            case KirinukiException kirinuki -> kirinuki.getMessage();
            default -> "The publication could not be completed.";
        };
        return message.length() > MAX_ERROR_LENGTH ? message.substring(0, MAX_ERROR_LENGTH) : message;
    }
}
