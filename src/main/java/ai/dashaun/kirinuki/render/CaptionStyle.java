package ai.dashaun.kirinuki.render;

public record CaptionStyle(
        boolean enabled,
        String template,
        boolean uppercase,
        int fontSize,
        int marginBottom,
        int wordsPerCaption,
        String position) {
}
