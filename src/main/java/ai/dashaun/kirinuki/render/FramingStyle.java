package ai.dashaun.kirinuki.render;

public record FramingStyle(
        String mode,
        String background,
        String backgroundColor,
        String backgroundEndColor,
        String backgroundAsset,
        Double foregroundScale,
        Double verticalPosition,
        Integer blurStrength) {

    public FramingStyle {
        mode = mode == null || mode.isBlank() ? "auto" : mode;
        background = background == null || background.isBlank() ? "solid" : background;
        backgroundColor = backgroundColor == null ? "#101210" : backgroundColor;
        backgroundEndColor = backgroundEndColor == null ? "#253321" : backgroundEndColor;
        backgroundAsset = backgroundAsset == null || backgroundAsset.isBlank() ? null : backgroundAsset;
        foregroundScale = foregroundScale == null ? 1.0 : foregroundScale;
        verticalPosition = verticalPosition == null ? 0.5 : verticalPosition;
        blurStrength = blurStrength == null ? 18 : blurStrength;
    }

    public static FramingStyle defaults() {
        return new FramingStyle("auto", "solid", "#101210", "#253321", null, 1.0, 0.5, 18);
    }

    public FramingStyle withMode(String value) {
        return new FramingStyle(value, background, backgroundColor, backgroundEndColor, backgroundAsset,
                foregroundScale, verticalPosition, blurStrength);
    }
}
