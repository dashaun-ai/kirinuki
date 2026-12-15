package ai.dashaun.kirinuki.edit;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.pipeline.Artifacts;
import ai.dashaun.kirinuki.storage.StorageService;

@Component
public class DesignedEditRecovery {

    private static final Logger log = LoggerFactory.getLogger(DesignedEditRecovery.class);

    private final DesignedEditRepository repository;
    private final StorageService storageService;

    public DesignedEditRecovery(DesignedEditRepository repository, StorageService storageService) {
        this.repository = repository;
        this.storageService = storageService;
    }

    @Order(Ordered.HIGHEST_PRECEDENCE)
    @EventListener(ApplicationReadyEvent.class)
    public void recoverInterruptedRenders() {
        List<DesignedEdit> interrupted = repository.findByStatusIn(
                List.of(DesignedEditStatus.QUEUED, DesignedEditStatus.RENDERING));
        for (DesignedEdit edit : interrupted) {
            edit.setStatus(DesignedEditStatus.FAILED);
            edit.setLastError("Render was interrupted by an application restart; start the render again");
            edit.setUpdatedAt(Instant.now());
            repository.save(edit);
            Path output = storageService.videoDirectory(edit.getVideoId().toString())
                    .resolve(Artifacts.DESIGNED_DIRECTORY)
                    .resolve("clip-" + edit.getClipIndex())
                    .resolve("designed.mp4");
            delete(output);
            delete(output.resolveSibling(output.getFileName().toString() + ".segments"));
        }
        if (!interrupted.isEmpty()) {
            log.info("Marked {} interrupted designed edit(s) as retryable", interrupted.size());
        }
    }

    private void delete(Path path) {
        if (!Files.exists(path)) {
            return;
        }
        try {
            if (!Files.isDirectory(path)) {
                Files.deleteIfExists(path);
                return;
            }
            try (var walk = Files.walk(path)) {
                walk.sorted(Comparator.reverseOrder()).forEach(item -> {
                    try {
                        Files.deleteIfExists(item);
                    } catch (IOException exception) {
                        log.warn("Could not delete interrupted designed edit artifact {}", item, exception);
                    }
                });
            }
        } catch (IOException exception) {
            log.warn("Could not clean interrupted designed edit artifact {}", path, exception);
        }
    }
}
