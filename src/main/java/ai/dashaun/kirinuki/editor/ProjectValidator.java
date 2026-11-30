package ai.dashaun.kirinuki.editor;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.edit.Shot;
import ai.dashaun.kirinuki.render.CaptionCue;
import ai.dashaun.kirinuki.render.CaptionStyle;
import ai.dashaun.kirinuki.scoring.ScoredCandidate;

@Component
public class ProjectValidator {

    private static final Set<String> TEMPLATES = Set.of("static", "fade", "pop", "slide", "karaoke");
    private static final Set<String> POSITIONS = Set.of("top", "middle", "bottom");

    public void validate(ProjectDocument document, ScoredCandidate scored) {
        if (document == null) {
            throw new InvalidProjectException("Project document is required");
        }
        double expectedStart = scored.candidate().start();
        double expectedDuration = scored.candidate().end() - expectedStart;
        if (!close(document.sourceStart(), expectedStart) || !close(document.sourceDuration(), expectedDuration)) {
            throw new InvalidProjectException("The original clip source range cannot be changed");
        }
        validateShots(document.shots(), document.sourceDuration());
        double duration = document.shots().stream().mapToDouble(Shot::duration).sum();
        if (!close(document.duration(), duration)) {
            throw new InvalidProjectException("Project duration must equal the sum of shot durations");
        }
        validateCaptions(document.captions(), expectedStart, expectedDuration);
        validateStyle(document.captionStyle());
        validateAudio(document.audio());
    }

    private void validateShots(List<Shot> shots, double sourceDuration) {
        if (shots == null || shots.isEmpty() || shots.size() > 200) {
            throw new InvalidProjectException("A project must contain between 1 and 200 shots");
        }
        Set<String> ids = new HashSet<>();
        double cursor = 0;
        for (Shot shot : shots) {
            if (shot == null || shot.id() == null || shot.id().isBlank() || !ids.add(shot.id())) {
                throw new InvalidProjectException("Every shot must have a unique id");
            }
            if (!finite(shot.in()) || !finite(shot.out()) || !finite(shot.sourceInOrDefault())) {
                throw new InvalidProjectException("Shot timings must be finite");
            }
            if (!close(shot.in(), cursor)) {
                throw new InvalidProjectException("Shots must be ordered and contiguous from time zero");
            }
            double duration = shot.duration();
            if (duration < 0.1 || duration > sourceDuration + 0.05) {
                throw new InvalidProjectException("Each shot must be at least 0.1 seconds and fit the source clip");
            }
            if (shot.sourceInOrDefault() < -0.001
                    || shot.sourceInOrDefault() + duration > sourceDuration + 0.05) {
                throw new InvalidProjectException("A shot points outside the original source clip");
            }
            if (shot.block() == null) {
                throw new InvalidProjectException("Every shot must have a block type");
            }
            if (shot.zoom() != null && (!finite(shot.zoom()) || shot.zoom() < 1 || shot.zoom() > 3)) {
                throw new InvalidProjectException("Shot zoom must be between 1 and 3");
            }
            if (shot.focus() != null && (!finite(shot.focus().x()) || !finite(shot.focus().y())
                    || !finite(shot.focus().w()) || !finite(shot.focus().h()) || shot.focus().x() < 0
                    || shot.focus().y() < 0 || shot.focus().w() <= 0 || shot.focus().h() <= 0
                    || shot.focus().x() + shot.focus().w() > 1.001
                    || shot.focus().y() + shot.focus().h() > 1.001)) {
                throw new InvalidProjectException("Crop regions must fit inside the source frame");
            }
            cursor = shot.out();
        }
    }

    private void validateCaptions(List<CaptionCue> captions, double sourceStart, double sourceDuration) {
        if (captions == null || captions.size() > 5000) {
            throw new InvalidProjectException("Caption list is missing or too large");
        }
        double sourceEnd = sourceStart + sourceDuration;
        for (CaptionCue cue : captions) {
            if (!finite(cue.start()) || !finite(cue.end()) || cue.end() <= cue.start()
                    || cue.start() < sourceStart - 0.05 || cue.end() > sourceEnd + 0.05) {
                throw new InvalidProjectException("Caption timings must stay inside the original clip");
            }
            if (cue.text() == null || cue.text().length() > 500) {
                throw new InvalidProjectException("Caption text must be at most 500 characters");
            }
        }
    }

    private void validateStyle(CaptionStyle style) {
        if (style == null || !TEMPLATES.contains(style.template()) || !POSITIONS.contains(style.position())
                || style.fontSize() < 20 || style.fontSize() > 160 || style.marginBottom() < 0
                || style.marginBottom() > 800 || style.wordsPerCaption() < 1 || style.wordsPerCaption() > 12) {
            throw new InvalidProjectException("Caption style settings are outside the supported range");
        }
    }

    private void validateAudio(AudioMix audio) {
        if (audio == null || !finite(audio.sourceVolume()) || !finite(audio.musicVolume())
                || audio.sourceVolume() < 0 || audio.sourceVolume() > 2 || audio.musicVolume() < 0
                || audio.musicVolume() > 1) {
            throw new InvalidProjectException("Audio levels are outside the supported range");
        }
    }

    private boolean finite(double value) {
        return Double.isFinite(value);
    }

    private boolean close(double left, double right) {
        return Math.abs(left - right) <= 0.05;
    }
}
