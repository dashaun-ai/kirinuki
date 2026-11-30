package ai.dashaun.kirinuki.editor;

import java.util.List;

import ai.dashaun.kirinuki.edit.Shot;
import ai.dashaun.kirinuki.render.CaptionCue;
import ai.dashaun.kirinuki.render.CaptionStyle;

public record ProjectDocument(
        double sourceStart,
        double sourceDuration,
        double duration,
        String theme,
        List<Shot> shots,
        List<CaptionCue> captions,
        CaptionStyle captionStyle,
        AudioMix audio) {
}
