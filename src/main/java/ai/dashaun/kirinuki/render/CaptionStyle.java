package ai.dashaun.kirinuki.render;

public record CaptionStyle(
        boolean enabled,
        String template,
        boolean uppercase,
        int fontSize,
        int marginBottom,
        int wordsPerCaption,
        String position,
        CaptionAppearance appearance) {

    public CaptionStyle {
        appearance = appearance == null ? CaptionAppearance.defaults() : appearance;
    }

    public CaptionStyle(boolean enabled, String template, boolean uppercase, int fontSize, int marginBottom,
            int wordsPerCaption, String position) {
        this(enabled, template, uppercase, fontSize, marginBottom, wordsPerCaption, position,
                CaptionAppearance.defaults());
    }

    public CaptionStyle withAppearance(CaptionAppearance value) {
        return new CaptionStyle(enabled, template, uppercase, fontSize, marginBottom, wordsPerCaption, position, value);
    }
}
