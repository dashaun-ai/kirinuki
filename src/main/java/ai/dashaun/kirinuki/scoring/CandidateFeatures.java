package ai.dashaun.kirinuki.scoring;

public record CandidateFeatures(
        int faceCount,
        double motion,
        boolean codeOnScreen,
        int sceneChanges,
        double silenceRatio,
        int speakerCount) {

    public static CandidateFeatures empty() {
        return new CandidateFeatures(0, 0.0, false, 0, 0.0, 0);
    }
}
