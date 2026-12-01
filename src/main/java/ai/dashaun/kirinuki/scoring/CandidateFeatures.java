package ai.dashaun.kirinuki.scoring;

public record CandidateFeatures(
        int faceCount,
        double motion,
        boolean codeOnScreen,
        int sceneChanges,
        double silenceRatio,
        int speakerCount,
        boolean visualAvailable,
        boolean audioAvailable,
        boolean speakersAvailable) {

    public CandidateFeatures(int faceCount, double motion, boolean codeOnScreen, int sceneChanges, double silenceRatio,
            int speakerCount) {
        this(faceCount, motion, codeOnScreen, sceneChanges, silenceRatio, speakerCount, true, true, true);
    }

    public static CandidateFeatures empty() {
        return new CandidateFeatures(0, 0.0, false, 0, 0.0, 0, false, false, false);
    }
}
