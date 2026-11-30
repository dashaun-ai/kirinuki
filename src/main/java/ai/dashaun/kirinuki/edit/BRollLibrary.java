package ai.dashaun.kirinuki.edit;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;

@Component
public class BRollLibrary {

    private static final Set<String> EXTENSIONS = Set.of("jpg", "jpeg", "png", "mp4", "webm", "mov");

    private final KirinukiPipelineProperties properties;
    private List<Path> assets;
    private long scannedAt;

    public BRollLibrary(KirinukiPipelineProperties properties) {
        this.properties = properties;
    }

    public synchronized Optional<Path> find(String query) {
        if (query == null || query.isBlank()) {
            return Optional.empty();
        }
        Path direct = Path.of(query);
        if (direct.isAbsolute() && Files.isRegularFile(direct) && supported(direct)) {
            return Optional.of(direct);
        }
        refreshIfExpired();
        List<String> keywords = Arrays.stream(query.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))
                .filter(keyword -> !keyword.isBlank())
                .distinct()
                .toList();
        return assets.stream()
                .map(asset -> new Match(asset, hits(asset, keywords)))
                .filter(match -> match.hits() > 0)
                .max(Comparator.comparingLong(Match::hits)
                        .thenComparing(match -> -match.asset().getFileName().toString().length())
                        .thenComparing(match -> match.asset().getFileName().toString(), Comparator.reverseOrder()))
                .map(Match::asset);
    }

    private long hits(Path asset, List<String> keywords) {
        String filename = asset.getFileName().toString().toLowerCase(Locale.ROOT);
        return keywords.stream().filter(filename::contains).count();
    }

    private void refreshIfExpired() {
        KirinukiPipelineProperties.Edit.BRoll config = properties.edit().broll();
        long now = System.nanoTime();
        if (assets != null && now - scannedAt < config.cacheTtl().toNanos()) {
            return;
        }
        assets = scan(config);
        scannedAt = now;
    }

    private List<Path> scan(KirinukiPipelineProperties.Edit.BRoll config) {
        Path directory = Path.of(config.directory());
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> paths = Files.list(directory)) {
            return paths.filter(Files::isRegularFile)
                    .filter(this::supported)
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .limit(Math.max(0, config.maxAssets()))
                    .toList();
        } catch (IOException exception) {
            return List.of();
        }
    }

    private boolean supported(Path path) {
        String filename = path.getFileName().toString();
        int dot = filename.lastIndexOf('.');
        return dot >= 0 && EXTENSIONS.contains(filename.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    private record Match(Path asset, long hits) {
    }
}
