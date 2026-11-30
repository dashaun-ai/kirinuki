package ai.dashaun.kirinuki.edit;

import java.util.List;

import ai.dashaun.kirinuki.render.CaptionCue;
import ai.dashaun.kirinuki.render.CaptionStyle;
import ai.dashaun.kirinuki.render.FramingStyle;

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
        CaptionStyle captionStyle,
        FramingStyle framing) {

    public Shot(double in, double out, ShotBlock block, String headline, String subline, List<String> lines,
            List<String> logos, String imageQuery, Double zoom, String transition, ShotType type, String speaker,
            List<String> speakers, KineticSpec kinetic, Region focus) {
        this(null, in, out, block, headline, subline, lines, logos, imageQuery, zoom, transition, type, speaker,
                speakers, kinetic, focus, in, null, null, null);
    }

    public Shot(String id, double in, double out, ShotBlock block, String headline, String subline, List<String> lines,
            List<String> logos, String imageQuery, Double zoom, String transition, ShotType type, String speaker,
            List<String> speakers, KineticSpec kinetic, Region focus, Double sourceIn, List<CaptionCue> captions,
            CaptionStyle captionStyle) {
        this(id, in, out, block, headline, subline, lines, logos, imageQuery, zoom, transition, type, speaker, speakers,
                kinetic, focus, sourceIn, captions, captionStyle, null);
    }

    public double duration() {
        return out - in;
    }

    public double sourceInOrDefault() {
        return sourceIn == null ? in : sourceIn;
    }

    public Shot withType(ShotType type) {
        return copy(type, speaker, kinetic, focus, captions, captionStyle, framing);
    }

    public Shot withSpeaker(String speaker) {
        return copy(type, speaker, kinetic, focus, captions, captionStyle, framing);
    }

    public Shot withKinetic(KineticSpec kinetic) {
        return copy(type, speaker, kinetic, focus, captions, captionStyle, framing);
    }

    public Shot withFocus(Region focus) {
        return copy(type, speaker, kinetic, focus, captions, captionStyle, framing);
    }

    public Shot withCaptions(List<CaptionCue> cues, CaptionStyle style) {
        return copy(type, speaker, kinetic, focus, cues, style, framing);
    }

    public Shot withInheritedFraming(FramingStyle inherited) {
        return framing == null ? copy(type, speaker, kinetic, focus, captions, captionStyle, inherited) : this;
    }

    public Shot withFraming(FramingStyle value) {
        return copy(type, speaker, kinetic, focus, captions, captionStyle, value);
    }

    private Shot copy(ShotType type, String speaker, KineticSpec kinetic, Region focus, List<CaptionCue> cues,
            CaptionStyle style, FramingStyle framing) {
        return new Shot(id, in, out, block, headline, subline, lines, logos, imageQuery, zoom, transition, type, speaker,
                speakers, kinetic, focus, sourceIn, cues, style, framing);
    }
}
