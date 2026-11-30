package ai.dashaun.kirinuki.vision;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.common.KirinukiException;
import tools.jackson.databind.ObjectMapper;

@Component
public class VisualFeatureExtractor {

    private static final Logger log = LoggerFactory.getLogger(VisualFeatureExtractor.class);

    private final FaceExtractor faceExtractor;
    private final ScreenAnalyzer screenAnalyzer;
    private final ObjectMapper objectMapper;

    public VisualFeatureExtractor(FaceExtractor faceExtractor, ScreenAnalyzer screenAnalyzer, ObjectMapper objectMapper) {
        this.faceExtractor = faceExtractor;
        this.screenAnalyzer = screenAnalyzer;
        this.objectMapper = objectMapper;
    }

    public void extract(Path source, Path target) {
        Path work = null;
        try {
            work = Files.createTempDirectory("kirinuki-visual");
            Path facesFile = work.resolve("faces.json");
            Path screenFile = work.resolve("screen.json");
            faceExtractor.extract(source, facesFile);
            screenAnalyzer.analyze(source, screenFile);
            FaceTracks faces = objectMapper.readValue(Files.readString(facesFile), FaceTracks.class);
            ScreenAnalysis screen = objectMapper.readValue(Files.readString(screenFile), ScreenAnalysis.class);
            Files.writeString(target, objectMapper.writeValueAsString(new VisualFeatures(faces, screen)));
        } catch (IOException exception) {
            throw new KirinukiException("Could not extract visual features from " + source, exception);
        } finally {
            deleteRecursively(work);
        }
    }

    private void deleteRecursively(Path root) {
        if (root == null) {
            return;
        }
        try (var walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException exception) {
                    log.warn("Could not delete temporary file {}", path, exception);
                }
            });
        } catch (IOException exception) {
            log.warn("Could not clean up temporary directory {}", root, exception);
        }
    }
}
