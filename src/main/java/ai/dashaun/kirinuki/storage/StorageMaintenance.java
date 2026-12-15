package ai.dashaun.kirinuki.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.config.KirinukiStorageProperties;
import ai.dashaun.kirinuki.edit.DesignedEdit;
import ai.dashaun.kirinuki.edit.DesignedEditRepository;
import ai.dashaun.kirinuki.edit.DesignedEditStatus;
import ai.dashaun.kirinuki.editor.ClipProject;
import ai.dashaun.kirinuki.editor.ClipProjectRepository;
import ai.dashaun.kirinuki.editor.ProjectRenderStatus;
import ai.dashaun.kirinuki.pipeline.PipelineOrchestrator;
import ai.dashaun.kirinuki.video.Video;
import ai.dashaun.kirinuki.video.VideoRepository;

@Component
public class StorageMaintenance {

    private static final Logger log = LoggerFactory.getLogger(StorageMaintenance.class);

    private final KirinukiStorageProperties properties;
    private final VideoRepository videoRepository;
    private final PipelineOrchestrator pipelineOrchestrator;
    private final ClipProjectRepository projectRepository;
    private final DesignedEditRepository designedEditRepository;
    private final Clock clock;
    private final Counter succeeded;
    private final Counter failed;
    private final Counter bytesReclaimed;
    private final Counter entriesDeleted;

    public StorageMaintenance(KirinukiStorageProperties properties, VideoRepository videoRepository,
            PipelineOrchestrator pipelineOrchestrator, ClipProjectRepository projectRepository,
            DesignedEditRepository designedEditRepository, Clock clock, MeterRegistry meterRegistry) {
        this.properties = properties;
        this.videoRepository = videoRepository;
        this.pipelineOrchestrator = pipelineOrchestrator;
        this.projectRepository = projectRepository;
        this.designedEditRepository = designedEditRepository;
        this.clock = clock;
        this.succeeded = meterRegistry.counter("kirinuki.storage.cleanup.runs", "outcome", "success");
        this.failed = meterRegistry.counter("kirinuki.storage.cleanup.runs", "outcome", "failed");
        this.bytesReclaimed = meterRegistry.counter("kirinuki.storage.cleanup.bytes");
        this.entriesDeleted = meterRegistry.counter("kirinuki.storage.cleanup.entries");
    }

    @Scheduled(fixedDelayString = "${kirinuki.storage.cleanup-interval:1h}",
            initialDelayString = "${kirinuki.storage.cleanup-initial-delay:1m}")
    public void cleanup() {
        if (!properties.cleanupEnabled()) {
            return;
        }
        try {
            CleanupSummary summary = cleanupExpired();
            succeeded.increment();
            bytesReclaimed.increment(summary.bytesReclaimed());
            entriesDeleted.increment(summary.entriesDeleted());
            if (summary.entriesDeleted() > 0) {
                log.info("Storage cleanup reclaimed {} bytes across {} entries", summary.bytesReclaimed(),
                        summary.entriesDeleted());
            }
        } catch (RuntimeException exception) {
            failed.increment();
            log.error("Storage cleanup failed", exception);
        }
    }

    CleanupSummary cleanupExpired() {
        Path root = properties.root().toAbsolutePath().normalize();
        if (!Files.exists(root)) {
            return CleanupSummary.EMPTY;
        }
        Set<UUID> knownVideos = videoRepository.findAll().stream().map(Video::getId).collect(Collectors.toSet());
        Set<UUID> activeRenders = activeRenderVideos();
        Instant temporaryCutoff = clock.instant().minus(positive(properties.temporaryMaxAge(), "temporaryMaxAge"));
        Instant orphanCutoff = clock.instant().minus(positive(properties.orphanMaxAge(), "orphanMaxAge"));
        CleanupAccumulator total = new CleanupAccumulator();
        try (Stream<Path> directories = Files.list(root)) {
            List<Path> candidates = directories
                    .filter(path -> Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
                    .filter(path -> videoId(path).isPresent())
                    .toList();
            for (Path directory : candidates) {
                UUID videoId = videoId(directory).orElseThrow();
                if (pipelineOrchestrator.isInFlight(videoId) || activeRenders.contains(videoId)) {
                    continue;
                }
                try {
                    if (!knownVideos.contains(videoId)) {
                        if (isOlderThan(directory, orphanCutoff)) {
                            deleteTree(directory, total);
                        }
                    } else {
                        cleanTemporaryEntries(directory, temporaryCutoff, total);
                    }
                } catch (IOException | RuntimeException exception) {
                    log.warn("Could not clean storage directory {}", directory, exception);
                }
            }
        } catch (IOException exception) {
            throw new ai.dashaun.kirinuki.common.KirinukiException("Could not inspect storage root " + root,
                    exception);
        }
        return total.summary();
    }

    private Set<UUID> activeRenderVideos() {
        Set<UUID> active = projectRepository.findByStatusIn(
                        List.of(ProjectRenderStatus.QUEUED, ProjectRenderStatus.RENDERING)).stream()
                .map(ClipProject::getVideoId)
                .collect(Collectors.toSet());
        designedEditRepository.findByStatusIn(
                        List.of(DesignedEditStatus.QUEUED, DesignedEditStatus.RENDERING)).stream()
                .map(DesignedEdit::getVideoId)
                .forEach(active::add);
        return active;
    }

    private void cleanTemporaryEntries(Path directory, Instant cutoff, CleanupAccumulator total) throws IOException {
        List<Path> entries;
        try (Stream<Path> walk = Files.walk(directory)) {
            entries = walk.filter(path -> !path.equals(directory)).toList();
        }
        for (Path path : entries) {
            if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
                continue;
            }
            String filename = path.getFileName().toString();
            boolean temporaryFile = Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) && filename.contains(".part");
            boolean temporaryDirectory = Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)
                    && filename.endsWith(".segments");
            if ((temporaryFile || temporaryDirectory) && isOlderThan(path, cutoff)) {
                deleteTree(path, total);
            }
        }
    }

    private boolean isOlderThan(Path path, Instant cutoff) throws IOException {
        Instant latest = Files.getLastModifiedTime(path, LinkOption.NOFOLLOW_LINKS).toInstant();
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            try (Stream<Path> walk = Files.walk(path)) {
                Optional<Instant> newest = walk.filter(item -> !item.equals(path))
                        .map(StorageMaintenance::modifiedAt)
                        .flatMap(Optional::stream)
                        .max(Comparator.naturalOrder());
                if (newest.isPresent()) {
                    latest = newest.get();
                }
            }
        }
        return latest.isBefore(cutoff);
    }

    private static Optional<Instant> modifiedAt(Path path) {
        try {
            return Optional.of(Files.getLastModifiedTime(path, LinkOption.NOFOLLOW_LINKS).toInstant());
        } catch (IOException exception) {
            return Optional.empty();
        }
    }

    private void deleteTree(Path root, CleanupAccumulator total) throws IOException {
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            total.add(Files.size(root));
            Files.deleteIfExists(root);
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            List<Path> entries = walk.sorted(Comparator.reverseOrder()).toList();
            for (Path path : entries) {
                if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                    total.add(Files.size(path));
                }
                Files.deleteIfExists(path);
            }
        }
    }

    private Optional<UUID> videoId(Path directory) {
        try {
            return Optional.of(UUID.fromString(directory.getFileName().toString()));
        } catch (IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    private Duration positive(Duration duration, String name) {
        if (duration.isNegative() || duration.isZero()) {
            throw new IllegalArgumentException("kirinuki.storage." + name + " must be positive");
        }
        return duration;
    }

    record CleanupSummary(long bytesReclaimed, long entriesDeleted) {
        private static final CleanupSummary EMPTY = new CleanupSummary(0, 0);
    }

    private static final class CleanupAccumulator {
        private long bytes;
        private long entries;

        private void add(long size) {
            bytes += size;
            entries++;
        }

        private CleanupSummary summary() {
            return new CleanupSummary(bytes, entries);
        }
    }
}
