package ai.dashaun.kirinuki.vision;

import java.util.List;

public record SpeakerSegments(List<SpeakerSegment> segments) {

    public static SpeakerSegments empty() {
        return new SpeakerSegments(List.of());
    }
}
