package ai.dashaun.kirinuki.vision;

import java.util.List;

public record ScreenAnalysis(ScreenRegion screenRegion, List<Double> screenChanges, boolean hasCode,
        List<ScreenSample> samples) {

    public ScreenAnalysis {
        if (screenChanges == null) {
            screenChanges = List.of();
        }
        if (samples == null) {
            samples = List.of();
        }
    }

    public ScreenAnalysis(ScreenRegion screenRegion, List<Double> screenChanges, boolean hasCode) {
        this(screenRegion, screenChanges, hasCode, List.of());
    }

    public static ScreenAnalysis empty() {
        return new ScreenAnalysis(null, List.of(), false, List.of());
    }
}
