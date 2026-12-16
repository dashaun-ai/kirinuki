package ai.dashaun.kirinuki.pipeline;

import java.util.Arrays;
import java.util.List;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.video.Video;
import ai.dashaun.kirinuki.video.VideoRepository;

@Component
@ConditionalOnProperty(prefix = "kirinuki.pipeline", name = "recovery-enabled", havingValue = "true", matchIfMissing = true)
class PipelineRecovery {

    private static final Logger log = LoggerFactory.getLogger(PipelineRecovery.class);
    private static final List<PipelineStatus> RESUMABLE_STATUSES = Arrays.stream(PipelineStatus.values())
            .filter(PipelineStatus::isResumable)
            .toList();

    private final VideoRepository videoRepository;
    private final PipelineOrchestrator pipelineOrchestrator;
    private final Counter started;
    private final Counter failures;

    PipelineRecovery(VideoRepository videoRepository, PipelineOrchestrator pipelineOrchestrator,
            MeterRegistry meterRegistry) {
        this.videoRepository = videoRepository;
        this.pipelineOrchestrator = pipelineOrchestrator;
        this.started = meterRegistry.counter("kirinuki.pipeline.recovery.started");
        this.failures = meterRegistry.counter("kirinuki.pipeline.recovery.failures");
    }

    @EventListener(ApplicationReadyEvent.class)
    void onReady() {
        Thread.ofVirtual().name("pipeline-recovery").start(this::resumeUnfinished);
    }

    void resumeUnfinished() {
        List<Video> stranded;
        try {
            stranded = videoRepository.findByStatusIn(RESUMABLE_STATUSES);
        } catch (RuntimeException exception) {
            failures.increment();
            log.error("Recovery scan failed; videos can still be re-driven with POST /videos/{id}/advance",
                    exception);
            return;
        }
        if (stranded.isEmpty()) {
            return;
        }
        log.info("Resuming {} unfinished video(s)", stranded.size());
        stranded.forEach(video -> {
            try {
                pipelineOrchestrator.startAsync(video.getId());
                started.increment();
            } catch (RuntimeException exception) {
                failures.increment();
                log.error("Could not resume video {}", video.getId(), exception);
            }
        });
    }
}
