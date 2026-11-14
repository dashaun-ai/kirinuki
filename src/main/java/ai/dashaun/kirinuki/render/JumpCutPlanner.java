package ai.dashaun.kirinuki.render;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;
import ai.dashaun.kirinuki.media.Silence;

@Component
public class JumpCutPlanner {

    public List<Segment> plan(double clipStart, double clipEnd, List<Silence> silences,
            KirinukiPipelineProperties properties) {
        KirinukiPipelineProperties.Render.JumpCuts jumpCuts = properties.render().jumpCuts();
        if (!jumpCuts.enabled()) {
            return List.of(new Segment(clipStart, clipEnd));
        }
        double minSilence = jumpCuts.minSilenceSeconds();
        double padding = jumpCuts.paddingSeconds();
        double minKeep = jumpCuts.minKeepSeconds();

        List<Segment> cuts = new ArrayList<>();
        for (Silence silence : silences) {
            if (silence.end() - silence.start() < minSilence) {
                continue;
            }
            if (silence.start() >= clipEnd || silence.end() <= clipStart) {
                continue;
            }
            double cutStart = Math.max(clipStart, silence.start() - padding);
            double cutEnd = Math.min(clipEnd, silence.end() + padding);
            if (cutStart < cutEnd) {
                cuts.add(new Segment(cutStart, cutEnd));
            }
        }

        List<Segment> keeps = new ArrayList<>();
        double position = clipStart;
        for (Segment cut : cuts) {
            if (cut.start() > position) {
                keeps.add(new Segment(position, cut.start()));
            }
            position = Math.max(position, cut.end());
        }
        if (position < clipEnd) {
            keeps.add(new Segment(position, clipEnd));
        }

        List<Segment> merged = mergeShortKeeps(keeps, minKeep);
        return merged.isEmpty() ? List.of(new Segment(clipStart, clipEnd)) : merged;
    }

    private List<Segment> mergeShortKeeps(List<Segment> keeps, double minKeep) {
        List<Segment> merged = new ArrayList<>();
        for (int index = 0; index < keeps.size(); index++) {
            Segment keep = keeps.get(index);
            if (keep.end() - keep.start() >= minKeep) {
                merged.add(keep);
                continue;
            }
            if (merged.isEmpty()) {
                if (index + 1 < keeps.size()) {
                    Segment next = keeps.get(index + 1);
                    merged.add(new Segment(keep.start(), next.end()));
                    index++;
                } else {
                    merged.add(keep);
                }
            } else {
                Segment last = merged.removeLast();
                merged.add(new Segment(last.start(), Math.max(last.end(), keep.end())));
            }
        }
        return merged;
    }

    public record Segment(double start, double end) {
    }
}
