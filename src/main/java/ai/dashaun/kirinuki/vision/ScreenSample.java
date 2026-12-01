package ai.dashaun.kirinuki.vision;

public record ScreenSample(double t, ScreenRegion screenRegion, boolean screenShare, boolean code) {

    public ScreenSample(double t, ScreenRegion screenRegion, boolean screenShare) {
        this(t, screenRegion, screenShare, false);
    }
}
