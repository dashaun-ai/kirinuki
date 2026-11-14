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

@Component
public class SubtitleWriter {

    private final KirinukiPipelineProperties properties;

    public SubtitleWriter(KirinukiPipelineProperties properties) {
        this.properties = properties;
    }

    public void write(List<Word> words, double clipStart, double clipEnd, Path target) {
        List<Word> inClip = words.stream()
                .filter(word -> word.end() > clipStart && word.start() < clipEnd)
                .toList();

        boolean uppercase = properties.render().subtitleUppercase();
        StringBuilder ass = new StringBuilder(header());
        for (List<Word> caption : group(inClip)) {
            double start = Math.max(0, caption.getFirst().start() - clipStart);
            double end = Math.min(clipEnd - clipStart, caption.getLast().end() - clipStart);
            String text = caption.stream().map(Word::text).reduce("", String::concat).strip();
            if (text.isEmpty()) {
                continue;
            }
            if (uppercase) {
                text = text.toUpperCase(Locale.ROOT);
            }
            String captionText = "karaoke".equals(properties.render().captionTemplate())
                    ? karaokeText(caption, uppercase)
                    : escapeAssText(text);
            ass.append("Dialogue: 0,%s,%s,Default,,0,0,0,,%s%s%n".formatted(timestamp(start), timestamp(end),
                    animationPrefix(), captionText));
        }
        try {
            Files.writeString(target, ass.toString());
        } catch (IOException exception) {
            throw new KirinukiException("Could not write subtitles to " + target, exception);
        }
    }

    private List<List<Word>> group(List<Word> words) {
        int perCaption = properties.render().wordsPerCaption();
        List<List<Word>> captions = new ArrayList<>();
        for (int index = 0; index < words.size(); index += perCaption) {
            captions.add(words.subList(index, Math.min(index + perCaption, words.size())));
        }
        return captions;
    }

    private String animationPrefix() {
        KirinukiPipelineProperties.Render render = properties.render();
        return switch (render.captionTemplate()) {
            case "static", "karaoke" -> "";
            case "fade" -> "{\\fad(150,150)}";
            case "pop" -> "{\\fscx80\\fscy80\\t(0,120,\\fscx110\\fscy110)\\t(120,200,\\fscx100\\fscy100)}";
            case "slide" -> {
                int x = render.width() / 2;
                int y = render.height() - render.subtitleMarginBottom();
                yield "{\\move(%d,%d,%d,%d,0,200)}".formatted(x, y + 40, x, y);
            }
            default -> throw new IllegalArgumentException("Unsupported caption template: " + render.captionTemplate());
        };
    }

    private String karaokeText(List<Word> caption, boolean uppercase) {
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < caption.size(); index++) {
            Word word = caption.get(index);
            String wordText = word.text();
            if (uppercase) {
                wordText = wordText.toUpperCase(Locale.ROOT);
            }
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

    private String header() {
        KirinukiPipelineProperties.Render render = properties.render();
        return """
                [Script Info]
                ScriptType: v4.00+
                PlayResX: %d
                PlayResY: %d

                [V4+ Styles]
                Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
                Style: Default,%s,%d,&H00FFFFFF,&H0000FFFF,&H00000000,&H80000000,-1,4,2,2,60,60,%d,1

                [Events]
                Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
                """.formatted(render.width(), render.height(), render.subtitleFont(), render.subtitleSize(),
                render.subtitleMarginBottom());
    }

    private String timestamp(double seconds) {
        long centis = Math.round(seconds * 100);
        long total = centis / 100;
        return "%d:%02d:%02d.%02d".formatted(total / 3600, (total % 3600) / 60, total % 60, centis % 100);
    }
}
