package ai.dashaun.kirinuki.render;

public record CaptionAppearance(
        String fontFamily,
        String fontAsset,
        Integer fontWeight,
        String textColor,
        String highlightColor,
        String outlineColor,
        Double outlineWidth,
        Double shadowDepth,
        String backgroundColor,
        Double backgroundOpacity) {

    public CaptionAppearance {
        fontFamily = blankToNull(fontFamily);
        fontAsset = blankToNull(fontAsset);
        fontWeight = fontWeight == null ? 700 : fontWeight;
        textColor = textColor == null ? "#FFFFFF" : textColor;
        highlightColor = highlightColor == null ? "#FFFF00" : highlightColor;
        outlineColor = outlineColor == null ? "#000000" : outlineColor;
        outlineWidth = outlineWidth == null ? 4.0 : outlineWidth;
        shadowDepth = shadowDepth == null ? 2.0 : shadowDepth;
        backgroundColor = backgroundColor == null ? "#000000" : backgroundColor;
        backgroundOpacity = backgroundOpacity == null ? 0.0 : backgroundOpacity;
    }

    public static CaptionAppearance defaults() {
        return new CaptionAppearance(null, null, 700, "#FFFFFF", "#FFFF00", "#000000", 4.0, 2.0,
                "#000000", 0.0);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
