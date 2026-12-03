package ai.dashaun.kirinuki.editor;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

import ai.dashaun.kirinuki.candidate.Candidate;
import ai.dashaun.kirinuki.edit.Region;
import ai.dashaun.kirinuki.edit.Shot;
import ai.dashaun.kirinuki.edit.ShotBlock;
import ai.dashaun.kirinuki.edit.ShotType;
import ai.dashaun.kirinuki.render.CaptionCue;
import ai.dashaun.kirinuki.render.CaptionStyle;
import ai.dashaun.kirinuki.render.FramingStyle;
import ai.dashaun.kirinuki.scoring.CandidateScore;
import ai.dashaun.kirinuki.scoring.ScoredCandidate;

class ProjectValidatorTest {

    private final ProjectValidator validator = new ProjectValidator();
    private final ScoredCandidate scored = new ScoredCandidate(new Candidate(1, 10, 20, 0, 1, "hello world"),
            new CandidateScore(8, 8, 8, 8, List.of(), "reason"), 80);

    @Test
    void should_allow_reordered_shots_with_independent_source_ranges() {
        ProjectDocument document = document(List.of(shot("second", 0, 5, 5), shot("first", 5, 10, 0)));

        assertThatCode(() -> validator.validate(document, scored)).doesNotThrowAnyException();
    }

    @Test
    void should_reject_a_gap_in_the_timeline() {
        ProjectDocument document = new ProjectDocument(10, 10, 10, "spring",
                List.of(shot("first", 1, 6, 0), shot("second", 6, 11, 5)), captions(), style(), audio());

        assertThatThrownBy(() -> validator.validate(document, scored))
                .isInstanceOf(InvalidProjectException.class)
                .hasMessageContaining("contiguous");
    }

    @Test
    void should_reject_footage_outside_the_original_clip() {
        ProjectDocument document = document(List.of(shot("first", 0, 10, 2)));

        assertThatThrownBy(() -> validator.validate(document, scored))
                .isInstanceOf(InvalidProjectException.class)
                .hasMessageContaining("outside");
    }

    @Test
    void should_reject_a_crop_outside_the_source_frame() {
        Shot shot = new Shot("first", 0, 10, ShotBlock.SOURCE, null, null, null, null, null, 1.0, null,
                ShotType.SPEAKER, null, null, null, new Region(.8, 0, .4, 1), 0.0, null, null);
        ProjectDocument document = document(List.of(shot));

        assertThatThrownBy(() -> validator.validate(document, scored))
                .isInstanceOf(InvalidProjectException.class)
                .hasMessageContaining("Crop");
    }

    @Test
    void should_accept_custom_project_and_shot_framing() {
        FramingStyle project = new FramingStyle("brand", "image", "#101210", "#253321", "asset:background.png",
                .9, .4, 18);
        FramingStyle override = new FramingStyle("blur-fill", "solid", "#101210", "#253321", null, 1.0, .5, 24);
        ProjectDocument document = document(List.of(shot("first", 0, 10, 0).withFraming(override)))
                .withFraming(project);

        assertThatCode(() -> validator.validate(document, scored)).doesNotThrowAnyException();
    }

    @Test
    void should_reject_an_image_background_without_an_asset() {
        ProjectDocument document = document(List.of(shot("first", 0, 10, 0)))
                .withFraming(new FramingStyle("brand", "image", "#101210", "#253321", null, 1.0, .5, 18));

        assertThatThrownBy(() -> validator.validate(document, scored))
                .isInstanceOf(InvalidProjectException.class)
                .hasMessageContaining("Framing");
    }

    @Test
    void should_allow_an_appended_custom_outro_without_changing_source_footage() {
        Shot outro = new Shot("outro", 10, 12.5, ShotBlock.OUTRO, "Follow for more", "@springofficehours",
                null, null, null, 1.0, null, ShotType.SPEAKER, null, null, null, null, 0.0, null, null);
        ProjectDocument document = new ProjectDocument(10, 10, 12.5, "spring",
                List.of(shot("source", 0, 10, 0), outro), captions(), style(), audio());

        assertThatCode(() -> validator.validate(document, scored)).doesNotThrowAnyException();
    }

    private ProjectDocument document(List<Shot> shots) {
        return new ProjectDocument(10, 10, 10, "spring", shots, captions(), style(), audio());
    }

    private Shot shot(String id, double in, double out, double sourceIn) {
        return new Shot(id, in, out, ShotBlock.SOURCE, null, null, null, null, null, 1.0, null, ShotType.SPEAKER,
                null, null, null, null, sourceIn, null, null);
    }

    private List<CaptionCue> captions() {
        return List.of(new CaptionCue("caption", 10, 11, "hello"));
    }

    private CaptionStyle style() {
        return new CaptionStyle(true, "pop", false, 78, 200, 3, "bottom");
    }

    private AudioMix audio() {
        return new AudioMix(1, 0, null);
    }
}
