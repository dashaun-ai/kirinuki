package ai.dashaun.kirinuki.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import ai.dashaun.kirinuki.common.KirinukiException;
import ai.dashaun.kirinuki.config.KirinukiStorageProperties;

@Service
public class StorageService {

    private static final String TEMPORARY_SUFFIX = ".part";
    private static final Logger log = LoggerFactory.getLogger(StorageService.class);

    private final Path root;

    public StorageService(KirinukiStorageProperties properties) {
        Objects.requireNonNull(properties, "kirinuki.storage properties must be set");
        this.root = Objects.requireNonNull(properties.root(), "kirinuki.storage.root must be set")
                .toAbsolutePath().normalize();
    }

    public Path videoDirectory(String videoId) {
        return safeResolve(root, Objects.requireNonNull(videoId, "videoId must not be null"));
    }

    public void deleteVideo(String videoId) {
        Path directory = videoDirectory(videoId);
        if (!Files.exists(directory)) {
            return;
        }
        try (var walk = Files.walk(directory)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException exception) {
                    throw new KirinukiException("Could not delete stored video data at " + path, exception);
                }
            });
        } catch (IOException exception) {
            throw new KirinukiException("Could not delete stored video data at " + directory, exception);
        }
    }

    public Path resolve(String videoId, String artifact) {
        return safeResolve(videoDirectory(videoId), Objects.requireNonNull(artifact, "artifact must not be null"));
    }

    public boolean exists(String videoId, String artifact) {
        return Files.exists(resolve(videoId, artifact));
    }

    public Path prepareFor(String videoId, String artifact) {
        Path target = resolve(videoId, artifact);
        try {
            Files.createDirectories(target.getParent());
        } catch (IOException exception) {
            throw new KirinukiException("Could not prepare storage path for " + target, exception);
        }
        return target;
    }

    public Path temporaryFor(String videoId, String artifact) {
        return prepareFor(videoId, temporaryName(artifact));
    }

    public void commit(String videoId, String artifact) {
        Path temporary = resolve(videoId, temporaryName(artifact));
        Path target = resolve(videoId, artifact);
        try {
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException exception) {
            throw new KirinukiException("Could not commit " + artifact + " for video " + videoId, exception);
        }
    }

    public void discardTemporary(String videoId, String artifact) {
        try {
            Files.deleteIfExists(resolve(videoId, temporaryName(artifact)));
        } catch (IOException exception) {
            log.warn("Could not discard partial {} for video {}", artifact, videoId, exception);
        }
    }

    public void discardTemporaryFamily(String videoId, String artifact) {
        Path temporary = resolve(videoId, temporaryName(artifact));
        String filename = temporary.getFileName().toString();
        String familyPrefix = filename.substring(0, filename.lastIndexOf('.')) + ".";
        try (var files = Files.list(temporary.getParent())) {
            files.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().startsWith(familyPrefix))
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException exception) {
                            log.warn("Could not discard stale partial {} for video {}", path, videoId, exception);
                        }
                    });
        } catch (IOException exception) {
            log.warn("Could not inspect stale partials for video {}", videoId, exception);
        }
    }

    private Path safeResolve(Path base, String segment) {
        Path resolved = base.resolve(segment).normalize();
        if (!resolved.startsWith(base.normalize())) {
            throw new KirinukiException("Invalid path segment: " + segment);
        }
        return resolved;
    }

    private String temporaryName(String artifact) {
        int extension = artifact.lastIndexOf('.');
        return extension < 0
                ? artifact + TEMPORARY_SUFFIX
                : artifact.substring(0, extension) + TEMPORARY_SUFFIX + artifact.substring(extension);
    }
}
