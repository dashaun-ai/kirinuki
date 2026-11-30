package ai.dashaun.kirinuki.vision;

import java.util.List;

public record VisualFeatures(FaceTracks faces, ScreenAnalysis screen, List<Double> transitions) {

    public VisualFeatures {
        if (faces == null) {
            faces = FaceTracks.empty();
        }
        if (screen == null) {
            screen = ScreenAnalysis.empty();
        }
        if (transitions == null) {
            transitions = List.of();
        }
    }

    public VisualFeatures(FaceTracks faces, ScreenAnalysis screen) {
        this(faces, screen, screen == null ? List.of() : screen.screenChanges());
    }

    public static VisualFeatures empty() {
        return new VisualFeatures(FaceTracks.empty(), ScreenAnalysis.empty(), List.of());
    }
}
