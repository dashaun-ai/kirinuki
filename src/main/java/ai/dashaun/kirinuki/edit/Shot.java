package ai.dashaun.kirinuki.edit;

import java.util.List;

import ai.dashaun.kirinuki.render.CaptionCue;
import ai.dashaun.kirinuki.render.CaptionStyle;

public record Shot(
        String id,
        double in,
        double out,
        ShotBlock block,
        String headline,
        String subline,
        List<String> lines,
        List<String> logos,
        String imageQuery,
        Double zoom,
        String transition,
        ShotType type,
        String speaker,
        List<String> speakers,
        KineticSpec kinetic,
        Region focus,
        Double sourceIn,
        List<CaptionCue> captions,
        CaptionStyle captionStyle) {

    public Shot(double in, double out, ShotBlock block, String headline, String subline, List<String> lines,
            List<String> logos, String imageQuery, Double zoom, String transition, ShotType type, String speaker,
            List<String> speakers, KineticSpec kinetic, Region focus) {
        this(null, in, out, block, headline, subline, lines, logos, imageQuery, zoom, transition, type, speaker,
                speakers, kinetic, focus, in, null, null);
    }

    public double duration() {
        return out - in;
    }

    public double sourceInOrDefault() {
        return sourceIn == null ? in : sourceIn;
    }

    public Shot withType(ShotType type) {
        return new Shot(id, in, out, block, headline, subline, lines, logos, imageQuery, zoom, transition, type, speaker,
                speakers, kinetic, focus, sourceIn, captions, captionStyle);
    }

    public Shot withSpeaker(String speaker) {
        return new Shot(id, in, out, block, headline, subline, lines, logos, imageQuery, zoom, transition, type, speaker,
                speakers, kinetic, focus, sourceIn, captions, captionStyle);
    }

    public Shot withKinetic(KineticSpec kinetic) {
        return new Shot(id, in, out, block, headline, subline, lines, logos, imageQuery, zoom, transition, type, speaker,
                speakers, kinetic, focus, sourceIn, captions, captionStyle);
    }

    public Shot withFocus(Region focus) {
        return new Shot(id, in, out, block, headline, subline, lines, logos, imageQuery, zoom, transition, type, speaker,
                speakers, kinetic, focus, sourceIn, captions, captionStyle);
    }

    public Shot withCaptions(List<CaptionCue> cues, CaptionStyle style) {
        return new Shot(id, in, out, block, headline, subline, lines, logos, imageQuery, zoom, transition, type, speaker,
                speakers, kinetic, focus, sourceIn, cues, style);
    }
}
