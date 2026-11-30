package ai.dashaun.kirinuki.vision;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.common.KirinukiException;
import ai.dashaun.kirinuki.pipeline.Artifacts;
import tools.jackson.databind.ObjectMapper;

@Component
public class VisualFeaturesReader {

    private final ObjectMapper objectMapper;

    public VisualFeaturesReader(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public VisualFeatures read(Path visualFeaturesFile) {
        return read(visualFeaturesFile, visualFeaturesFile.resolveSibling(Artifacts.FACES),
                visualFeaturesFile.resolveSibling(Artifacts.SCREEN_ANALYSIS));
    }

    public VisualFeatures read(Path visualFeaturesFile, Path facesFile, Path screenFile) {
        if (Files.exists(visualFeaturesFile)) {
            return readRequired(visualFeaturesFile, VisualFeatures.class);
        }
        FaceTracks faces = readOptional(facesFile, FaceTracks.class, FaceTracks.empty());
        ScreenAnalysis screen = readOptional(screenFile, ScreenAnalysis.class, ScreenAnalysis.empty());
        return new VisualFeatures(faces, screen);
    }

    private <T> T readOptional(Path source, Class<T> type, T empty) {
        return Files.exists(source) ? readRequired(source, type) : empty;
    }

    private <T> T readRequired(Path source, Class<T> type) {
        try {
            return objectMapper.readValue(Files.readString(source), type);
        } catch (IOException exception) {
            throw new KirinukiException("Could not read visual features from " + source, exception);
        }
    }
}
