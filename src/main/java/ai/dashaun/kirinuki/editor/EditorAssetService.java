package ai.dashaun.kirinuki.editor;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import ai.dashaun.kirinuki.common.KirinukiException;
import ai.dashaun.kirinuki.storage.StorageService;
import ai.dashaun.kirinuki.video.VideoRepository;

@Service
public class EditorAssetService {

    private static final Set<String> EXTENSIONS = Set.of("jpg", "jpeg", "png", "webp", "mp4", "webm", "mov",
            "mp3", "wav", "m4a", "aac", "ogg");

    private final StorageService storageService;
    private final VideoRepository videoRepository;

    public EditorAssetService(StorageService storageService, VideoRepository videoRepository) {
        this.storageService = storageService;
        this.videoRepository = videoRepository;
    }

    public List<AssetResponse> list(UUID videoId) {
        Path directory = storageService.resolve(videoId.toString(), "editor/assets");
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> paths = Files.list(directory)) {
            return paths.filter(Files::isRegularFile)
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .map(path -> response(videoId, path.getFileName().toString()))
                    .toList();
        } catch (IOException exception) {
            throw new KirinukiException("Could not list editor assets for " + videoId, exception);
        }
    }

    public AssetResponse upload(UUID videoId, MultipartFile file) {
        if (!videoRepository.existsById(videoId)) {
            throw new ai.dashaun.kirinuki.common.VideoNotFoundException(videoId);
        }
        if (file == null || file.isEmpty() || file.getOriginalFilename() == null) {
            throw new InvalidProjectException("Choose a non-empty media file");
        }
        String original = Path.of(file.getOriginalFilename()).getFileName().toString();
        String extension = extension(original);
        if (!EXTENSIONS.contains(extension)) {
            throw new InvalidProjectException("Unsupported asset type: " + extension);
        }
        String filename = UUID.randomUUID() + "." + extension;
        Path target = storageService.prepareFor(videoId.toString(), "editor/assets/" + filename);
        Path temporary = target.resolveSibling(target.getFileName() + ".part");
        try (InputStream input = file.getInputStream()) {
            Files.copy(input, temporary, StandardCopyOption.REPLACE_EXISTING);
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException exception) {
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException ignored) {
            }
            throw new KirinukiException("Could not store editor asset " + original, exception);
        }
        return response(videoId, filename);
    }

    public Path resolve(UUID videoId, String filename) {
        if (filename == null || !filename.matches("[A-Za-z0-9._-]+")) {
            throw new InvalidProjectException("Invalid asset filename");
        }
        Path path = storageService.resolve(videoId.toString(), "editor/assets/" + filename);
        if (!Files.isRegularFile(path)) {
            throw new InvalidProjectException("Asset does not exist: " + filename);
        }
        return path;
    }

    public Path resolveReference(UUID videoId, String reference) {
        if (reference == null || !reference.startsWith("asset:")) {
            throw new InvalidProjectException("Invalid editor asset reference");
        }
        return resolve(videoId, reference.substring("asset:".length()));
    }

    public String kind(String filename) {
        String extension = extension(filename);
        if (Set.of("mp3", "wav", "m4a", "aac", "ogg").contains(extension)) {
            return "audio";
        }
        if (Set.of("mp4", "webm", "mov").contains(extension)) {
            return "video";
        }
        return "image";
    }

    private AssetResponse response(UUID videoId, String filename) {
        return new AssetResponse(filename, "/videos/" + videoId + "/editor/assets/" + filename, kind(filename));
    }

    private String extension(String filename) {
        int dot = filename.lastIndexOf('.');
        if (dot < 1 || dot == filename.length() - 1) {
            throw new InvalidProjectException("Asset filename must have a supported extension");
        }
        return filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
