package ai.dashaun.kirinuki.editor;

import java.util.List;

import ai.dashaun.kirinuki.edit.Shot;
import ai.dashaun.kirinuki.render.CaptionCue;
import ai.dashaun.kirinuki.render.CaptionStyle;
import ai.dashaun.kirinuki.render.FramingStyle;

public record ProjectDocument(
        double sourceStart,
        double sourceDuration,
        double duration,
        String theme,
        List<Shot> shots,
        List<CaptionCue> captions,
        CaptionStyle captionStyle,
        AudioMix audio,
        FramingStyle framing) {

    public ProjectDocument {
        framing = framing == null ? FramingStyle.defaults() : framing;
    }

    public ProjectDocument(double sourceStart, double sourceDuration, double duration, String theme, List<Shot> shots,
            List<CaptionCue> captions, CaptionStyle captionStyle, AudioMix audio) {
        this(sourceStart, sourceDuration, duration, theme, shots, captions, captionStyle, audio,
                FramingStyle.defaults());
    }

    public ProjectDocument withFraming(FramingStyle value) {
        return new ProjectDocument(sourceStart, sourceDuration, duration, theme, shots, captions, captionStyle, audio,
                value);
    }
}
