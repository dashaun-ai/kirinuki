package ai.dashaun.kirinuki.render;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.candidate.Word;
import ai.dashaun.kirinuki.common.KirinukiException;
import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;
import ai.dashaun.kirinuki.media.FfmpegClient;

@Component
public class SubtitleWriter {

    private final KirinukiPipelineProperties properties;

    public SubtitleWriter(KirinukiPipelineProperties properties) {
        this.properties = properties;
    }

    public void write(List<Word> words, double clipStart, double clipEnd, Path target) {
        write(words, clipStart, clipEnd, target, null, null);
    }

    public void write(List<Word> words, double clipStart, double clipEnd, Path target, List<CaptionCue> customCues,
            CaptionStyle requestedStyle) {
        CaptionStyle style = requestedStyle == null ? configuredStyle() : requestedStyle;
        StringBuilder ass = new StringBuilder(header(style));
        if (style.enabled()) {
            if (customCues == null) {
                appendTranscriptCaptions(ass, words, clipStart, clipEnd, style);
            } else {
                appendCustomCaptions(ass, customCues, clipStart, clipEnd, style);
            }
        }
        try {
            Files.writeString(target, ass.toString());
        } catch (IOException exception) {
            throw new KirinukiException("Could not write subtitles to " + target, exception);
        }
    }

    private void appendTranscriptCaptions(StringBuilder ass, List<Word> words, double clipStart, double clipEnd,
            CaptionStyle style) {
        List<Word> inClip = words.stream()
                .filter(word -> word.end() > clipStart && word.start() < clipEnd)
                .toList();
        for (List<Word> caption : group(inClip, style.wordsPerCaption())) {
            String text = caption.stream().map(Word::text).reduce("", String::concat).strip();
            String captionText = "karaoke".equals(style.template())
                    ? karaokeText(caption, style.uppercase())
                    : escapeAssText(applyCase(text, style));
            appendCaption(ass, caption.getFirst().start(), caption.getLast().end(), clipStart, clipEnd, captionText,
                    style);
        }
    }

    private void appendCustomCaptions(StringBuilder ass, List<CaptionCue> cues, double clipStart, double clipEnd,
            CaptionStyle style) {
        cues.stream()
                .filter(cue -> cue.end() > clipStart && cue.start() < clipEnd)
                .forEach(cue -> {
                    String text = escapeAssText(applyCase(cue.text(), style));
                    if ("karaoke".equals(style.template())) {
                        long duration = Math.max(1, Math.round((cue.end() - cue.start()) * 100));
                        text = "{\\k%d}".formatted(duration) + text;
                    }
                    appendCaption(ass, cue.start(), cue.end(), clipStart, clipEnd, text, style);
                });
    }

    private void appendCaption(StringBuilder ass, double start, double end, double clipStart, double clipEnd,
            String text, CaptionStyle style) {
        if (text.isBlank()) {
            return;
        }
        double rebasedStart = Math.max(0, start - clipStart);
        double rebasedEnd = Math.min(clipEnd - clipStart, end - clipStart);
        if (rebasedEnd <= rebasedStart) {
            return;
        }
        ass.append("Dialogue: 0,%s,%s,Default,,0,0,0,,%s%s%n".formatted(timestamp(rebasedStart),
                timestamp(rebasedEnd), animationPrefix(style), text));
    }

    private String applyCase(String text, CaptionStyle style) {
        return style.uppercase() ? text.toUpperCase(Locale.ROOT) : text;
    }

    private List<List<Word>> group(List<Word> words, int perCaption) {
        int size = Math.max(1, perCaption);
        List<List<Word>> captions = new ArrayList<>();
        for (int index = 0; index < words.size(); index += size) {
            captions.add(words.subList(index, Math.min(index + size, words.size())));
        }
        return captions;
    }

    private String animationPrefix(CaptionStyle style) {
        KirinukiPipelineProperties.Render render = properties.render();
        return switch (style.template()) {
            case "static", "karaoke" -> "";
            case "fade" -> "{\\fad(150,150)}";
            case "pop" -> "{\\fscx80\\fscy80\\t(0,120,\\fscx110\\fscy110)\\t(120,200,\\fscx100\\fscy100)}";
            case "slide" -> {
                int x = render.width() / 2;
                int y = switch (style.position()) {
                    case "top" -> style.marginBottom();
                    case "middle" -> render.height() / 2;
                    default -> render.height() - style.marginBottom();
                };
                yield "{\\move(%d,%d,%d,%d,0,200)}".formatted(x, y + 40, x, y);
            }
            default -> throw new IllegalArgumentException("Unsupported caption template: " + style.template());
        };
    }

    private String karaokeText(List<Word> caption, boolean uppercase) {
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < caption.size(); index++) {
            Word word = caption.get(index);
            String wordText = uppercase ? word.text().toUpperCase(Locale.ROOT) : word.text();
            if (index == 0) {
                wordText = wordText.stripLeading();
            }
            if (index == caption.size() - 1) {
                wordText = wordText.stripTrailing();
            }
            long duration = Math.max(1, Math.round((word.end() - word.start()) * 100));
            text.append("{\\k%d}".formatted(duration)).append(escapeAssText(wordText));
        }
        return text.toString();
    }

    private String escapeAssText(String text) {
        return text
                .replace("\\", "\\\\")
                .replace("{", "\\{")
                .replace("}", "\\}")
                .replace("\n", " ");
    }

    public String filter(Path subtitles, CaptionStyle style) {
        StringBuilder filter = new StringBuilder("subtitles=" + FfmpegClient.escapeFilterPath(subtitles));
        if (style != null && style.appearance().fontAsset() != null) {
            Path font = Path.of(style.appearance().fontAsset());
            if (Files.isRegularFile(font) && font.getParent() != null) {
                filter.append(":fontsdir=").append(FfmpegClient.escapeFilterPath(font.getParent()));
            }
        }
        return filter.toString();
    }

    private CaptionStyle configuredStyle() {
        KirinukiPipelineProperties.Render render = properties.render();
        return new CaptionStyle(true, render.captionTemplate(), render.subtitleUppercase(), render.subtitleSize(),
                render.subtitleMarginBottom(), render.wordsPerCaption(), "bottom");
    }

    private String header(CaptionStyle style) {
        KirinukiPipelineProperties.Render render = properties.render();
        CaptionAppearance appearance = style.appearance();
        int alignment = switch (style.position()) {
            case "top" -> 8;
            case "middle" -> 5;
            default -> 2;
        };
        String font = appearance.fontFamily() == null ? render.subtitleFont() : appearance.fontFamily();
        int bold = appearance.fontWeight() >= 600 ? -1 : 0;
        int borderStyle = appearance.backgroundOpacity() > 0 ? 3 : 1;
        double backgroundOpacity = appearance.backgroundOpacity() > 0 ? appearance.backgroundOpacity() : 0.5;
        return """
                [Script Info]
                ScriptType: v4.00+
                PlayResX: %d
                PlayResY: %d

                [V4+ Styles]
                Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Outline, Shadow, BorderStyle, Alignment, MarginL, MarginR, MarginV, Encoding
                Style: Default,%s,%d,%s,%s,%s,%s,%d,%s,%s,%d,%d,60,60,%d,1

                [Events]
                Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
                """.formatted(render.width(), render.height(), font, style.fontSize(),
                assColor(appearance.textColor(), 1), assColor(appearance.highlightColor(), 1),
                assColor(appearance.outlineColor(), 1), assColor(appearance.backgroundColor(), backgroundOpacity), bold,
                appearance.outlineWidth(), appearance.shadowDepth(), borderStyle, alignment, style.marginBottom());
    }

    private String assColor(String color, double opacity) {
        int red = Integer.parseInt(color.substring(1, 3), 16);
        int green = Integer.parseInt(color.substring(3, 5), 16);
        int blue = Integer.parseInt(color.substring(5, 7), 16);
        int alpha = (int) Math.round((1 - opacity) * 255);
        return "&H%02X%02X%02X%02X".formatted(alpha, blue, green, red);
    }

    private String timestamp(double seconds) {
        long centis = Math.round(seconds * 100);
        long total = centis / 100;
        return "%d:%02d:%02d.%02d".formatted(total / 3600, (total % 3600) / 60, total % 60, centis % 100);
    }
}
