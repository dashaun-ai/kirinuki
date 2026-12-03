package ai.dashaun.kirinuki.edit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;

import ai.dashaun.kirinuki.candidate.Word;
import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;
import ai.dashaun.kirinuki.config.KirinukiPipelineProperties.Edit.Renderer;
import ai.dashaun.kirinuki.vision.Scene;
import ai.dashaun.kirinuki.vision.SceneSpeaker;
import ai.dashaun.kirinuki.vision.ScreenRegion;
import ai.dashaun.kirinuki.vision.FaceTracks;
import ai.dashaun.kirinuki.vision.SpeakerActivity;

class EditPlanValidatorTest {

    private final KirinukiPipelineProperties properties = new KirinukiPipelineProperties(
            null, null, null, null, null, null, null, null, null, null,
            new KirinukiPipelineProperties.Edit(true, true, 3, "spring", "llama4:latest", 0.4, 2048, 0.8, 6, 12,
                    0.6, null, null, null, null, null, null, null, Renderer.HYBRID, true, Duration.ofMinutes(30)),
            null, null);

    private final EditPlanValidator validator = new EditPlanValidator(properties);

    private EditPlanValidator validatorWith(Renderer renderer, boolean multiSpeaker) {
        return new EditPlanValidator(new KirinukiPipelineProperties(
                null, null, null, null, null, null, null, null, null, null,
                new KirinukiPipelineProperties.Edit(true, true, 3, "spring", "llama4:latest", 0.4, 2048, 0.8, 6, 12,
                        0.6, null, null, null, null, null, null, null, renderer, multiSpeaker, Duration.ofMinutes(30)),
                null, null));
    }

    @Test
    void should_fill_gap_with_source_when_shots_do_not_touch() {
        EditPlan plan = plan(shot(0, 2, ShotBlock.SLAM, "Virtual threads", null, null, null, null));

        EditPlan result = validator.validateAndRepair(plan, 8, null, List.of());

        assertThat(result.shots().get(0).block()).isEqualTo(ShotBlock.SLAM);
        assertThat(result.shots().get(1).block()).isEqualTo(ShotBlock.SOURCE);
        assertThat(result.shots()).hasSize(2);
        assertThat(result.shots().get(1).in()).isEqualTo(2);
        assertThat(result.shots().get(1).out()).isEqualTo(8);
    }

    @Test
    void should_clamp_shots_to_clip_duration() {
        EditPlan plan = plan(shot(-1, 7, ShotBlock.SLAM, "Text", null, null, null, null));

        EditPlan result = validator.validateAndRepair(plan, 5, null, List.of());

        assertThat(result.shots()).allMatch(s -> s.in() >= 0 && s.out() <= 5);
        assertThat(result.shots().get(0).in()).isEqualTo(0);
    }

    @Test
    void should_trim_overlaps_so_earlier_shot_wins() {
        EditPlan plan = plan(
                shot(0, 3, ShotBlock.SLAM, "One", null, null, null, null),
                shot(2, 4, ShotBlock.HIGHLIGHT, "Two", "sub", null, null, null),
                shot(4, 10, ShotBlock.SOURCE, null, null, null, null, null));

        EditPlan result = validator.validateAndRepair(plan, 10, null, List.of());

        assertThat(result.shots().get(0).block()).isEqualTo(ShotBlock.SLAM);
        assertThat(result.shots().get(0).out()).isEqualTo(3);
        assertThat(result.shots().get(1).block()).isEqualTo(ShotBlock.HIGHLIGHT);
        assertThat(result.shots().get(1).in()).isEqualTo(3);
    }

    @Test
    void should_drop_shots_shorter_than_minimum_duration() {
        EditPlan plan = plan(shot(0, 0.5, ShotBlock.SLAM, "Too short", null, null, null, null));

        EditPlan result = validator.validateAndRepair(plan, 5, null, List.of());

        assertThat(result.shots()).allMatch(s -> s.block() != ShotBlock.SLAM);
    }

    @Test
    void should_split_source_shots_longer_than_max_source_seconds() {
        EditPlan plan = plan(shot(0, 15, ShotBlock.SOURCE, null, null, null, null, null));

        EditPlan result = validator.validateAndRepair(plan, 15, null, List.of());

        List<Shot> sourceShots = result.shots().stream().filter(s -> s.block() == ShotBlock.SOURCE).toList();
        assertThat(sourceShots).allMatch(s -> s.out() - s.in() <= 12);
    }

    @Test
    void should_convert_non_source_shots_longer_than_max_shot_seconds() {
        EditPlan plan = plan(shot(0, 8, ShotBlock.SLAM, "Long", null, null, null, null));

        EditPlan result = validator.validateAndRepair(plan, 8, null, List.of());

        assertThat(result.shots().get(0).out() - result.shots().get(0).in()).isLessThanOrEqualTo(6);
    }

    @Test
    void should_cap_non_source_coverage_at_max_designed_ratio() {
        EditPlan plan = plan(
                shot(0, 3, ShotBlock.SLAM, "A", null, null, null, null),
                shot(3, 6, ShotBlock.HIGHLIGHT, "B", "sub", null, null, null),
                shot(6, 10, ShotBlock.SOURCE, null, null, null, null, null));

        EditPlan result = validator.validateAndRepair(plan, 10, null, List.of());

        double designed = result.shots().stream()
                .filter(s -> s.block() != ShotBlock.SOURCE)
                .filter(s -> s.block() != ShotBlock.OUTRO)
                .mapToDouble(s -> s.out() - s.in())
                .sum();
        assertThat(designed / 10).isLessThanOrEqualTo(0.6);
    }

    @Test
    void should_repair_slam_with_too_many_words_to_source() {
        EditPlan plan = plan(shot(0, 2, ShotBlock.SLAM, "This is way too many words", null, null, null, null));

        EditPlan result = validator.validateAndRepair(plan, 5, null, List.of());

        assertThat(result.shots().get(0).block()).isEqualTo(ShotBlock.SOURCE);
    }

    @Test
    void should_repair_highlight_missing_subline_to_source() {
        EditPlan plan = plan(shot(0, 2, ShotBlock.HIGHLIGHT, "Headline", null, null, null, null));

        EditPlan result = validator.validateAndRepair(plan, 5, null, List.of());

        assertThat(result.shots().get(0).block()).isEqualTo(ShotBlock.SOURCE);
    }

    @Test
    void should_filter_logos_to_bundled_library() {
        EditPlan plan = plan(shot(0, 2, ShotBlock.LOGO_WALL, null, null, null,
                List.of("spring", "unknown-logo", "docker"), null));

        EditPlan result = validator.validateAndRepair(plan, 5, null, List.of());

        assertThat(result.shots().get(0).logos()).containsExactly("spring", "docker");
    }

    @Test
    void should_convert_logo_wall_with_no_known_logos_to_source() {
        EditPlan plan = plan(shot(0, 2, ShotBlock.LOGO_WALL, null, null, null, List.of("unknown"), null));

        EditPlan result = validator.validateAndRepair(plan, 5, null, List.of());

        assertThat(result.shots().get(0).block()).isEqualTo(ShotBlock.SOURCE);
    }

    @Test
    void should_not_force_an_outro_or_shorten_the_source() {
        EditPlan plan = plan(shot(0, 2, ShotBlock.SOURCE, null, null, null, null, null));

        EditPlan result = validator.validateAndRepair(plan, 5, null, List.of());

        assertThat(result.shots()).allMatch(s -> s.block() == ShotBlock.SOURCE);
        assertThat(result.shots().getLast().out()).isEqualTo(5);
    }

    @Test
    void should_convert_a_model_outro_back_to_source() {
        EditPlan plan = plan(
                shot(0, 3, ShotBlock.SOURCE, null, null, null, null, null),
                shot(3, 5, ShotBlock.OUTRO, "Follow for more", null, null, null, null));

        EditPlan result = validator.validateAndRepair(plan, 5, null, List.of());

        assertThat(result.shots()).allMatch(s -> s.block() == ShotBlock.SOURCE);
        assertThat(result.shots().getLast().out()).isEqualTo(5);
    }

    @Test
    void should_snap_emphasis_to_nearest_word_start() {
        EditPlan plan = new EditPlan(1, "spring", List.of(shot(0, 5, ShotBlock.SOURCE, null, null, null, null, null)),
                List.of(new Emphasis("virtual", 1.2, EmphasisKind.PUNCH)));
        List<Word> words = List.of(new Word("hello", 0.5, 0.9), new Word("virtual", 1.4, 1.8));

        EditPlan result = validator.validateAndRepair(plan, 5, null, words);

        assertThat(result.emphasis()).hasSize(1);
        assertThat(result.emphasis().getFirst().at()).isEqualTo(1.4);
    }

    @Test
    void should_fail_when_repair_leaves_no_shots() {
        EditPlan plan = plan();

        assertThatThrownBy(() -> validator.validateAndRepair(plan, 0, null, List.of()))
                .isInstanceOf(InvalidEditPlanException.class);
    }

    @Test
    void should_convert_code_shots_to_speaker_when_screen_has_no_code() {
        EditPlan plan = plan(new Shot(0, 5, ShotBlock.CODE, null, null, List.of("line"), null, null, null, null,
                ShotType.CODE, "A", null, null, null));
        Scene scene = scene(false, List.of(new SceneSpeaker("A", "track-1")));

        EditPlan result = validator.validateAndRepair(plan, 5, scene, List.of());

        assertThat(result.shots().get(0).type()).isEqualTo(ShotType.SPEAKER);
        assertThat(result.shots().get(0).block()).isEqualTo(ShotBlock.SOURCE);
    }

    @Test
    void should_convert_kinetic_without_spec_to_speaker() {
        EditPlan plan = plan(new Shot(0, 5, ShotBlock.SLAM, "Java", null, null, null, null, null, null,
                ShotType.KINETIC, null, null, null, null));
        Scene scene = scene(false, List.of());

        EditPlan result = validator.validateAndRepair(plan, 5, scene, List.of());

        assertThat(result.shots().get(0).type()).isEqualTo(ShotType.SPEAKER);
        assertThat(result.shots().get(0).block()).isEqualTo(ShotBlock.SOURCE);
    }

    @Test
    void should_balance_dominant_speaker() {
        EditPlan plan = plan(
                new Shot(0, 8, ShotBlock.SOURCE, null, null, null, null, null, null, null, ShotType.SPEAKER, "A",
                        null, null, null),
                new Shot(8, 10, ShotBlock.SOURCE, null, null, null, null, null, null, null, ShotType.SPEAKER, "B",
                        null, null, null));
        Scene scene = scene(false, List.of(new SceneSpeaker("A", "track-1"), new SceneSpeaker("B", "track-2")));

        EditPlan result = validator.validateAndRepair(plan, 10, scene, List.of());

        long speakerA = result.shots().stream().filter(s -> "A".equals(s.speaker())).count();
        long speakerB = result.shots().stream().filter(s -> "B".equals(s.speaker())).count();
        assertThat(speakerA).isLessThanOrEqualTo(speakerB + 1);
    }

    @Test
    void should_convert_kinetic_to_speaker_when_renderer_is_ffmpeg() {
        EditPlan plan = plan(new Shot(0, 5, ShotBlock.SOURCE, null, null, null, null, null, null, null,
                ShotType.KINETIC, null, null, new KineticSpec(null, null, null), null));

        EditPlan result = validatorWith(Renderer.FFMPEG, true).validateAndRepair(plan, 5, null, List.of());

        assertThat(result.shots().get(0).type()).isEqualTo(ShotType.SPEAKER);
        assertThat(result.shots().get(0).block()).isEqualTo(ShotBlock.SOURCE);
    }

    @Test
    void should_keep_kinetic_when_renderer_is_hybrid() {
        EditPlan plan = plan(new Shot(0, 5, ShotBlock.SOURCE, null, null, null, null, null, null, null,
                ShotType.KINETIC, null, null, new KineticSpec(null, null, null), null));

        EditPlan result = validator.validateAndRepair(plan, 5, null, List.of());

        assertThat(result.shots().get(0).type()).isEqualTo(ShotType.KINETIC);
    }

    @Test
    void should_convert_code_and_dialogue_and_mixed_to_speaker_when_renderer_is_kinetic() {
        EditPlan plan = plan(
                new Shot(0, 2, ShotBlock.CODE, null, null, List.of("line"), null, null, null, null, ShotType.CODE,
                        null, null, null, null),
                new Shot(2, 3, ShotBlock.SOURCE, null, null, null, null, null, null, null, ShotType.DIALOGUE_2UP, null,
                        List.of("A", "B"), null, null),
                new Shot(3, 5, ShotBlock.SOURCE, null, null, null, null, null, null, null, ShotType.MIXED, null, null,
                        null, null));
        Scene scene = scene(true, List.of(new SceneSpeaker("A", "track-1"), new SceneSpeaker("B", "track-2")));

        EditPlan result = validatorWith(Renderer.KINETIC, true).validateAndRepair(plan, 5, scene, List.of());

        List<ShotType> types = result.shots().stream().filter(s -> s.block() == ShotBlock.SOURCE).map(Shot::type)
                .toList();
        assertThat(types).containsOnly(ShotType.SPEAKER);
    }

    @Test
    void should_convert_dialogue_layouts_to_speaker_when_multi_speaker_disabled() {
        EditPlan plan = plan(
                new Shot(0, 2, ShotBlock.SOURCE, null, null, null, null, null, null, null, ShotType.DIALOGUE_2UP, null,
                        List.of("A", "B"), null, null),
                new Shot(2, 4, ShotBlock.SOURCE, null, null, null, null, null, null, null, ShotType.DIALOGUE_3UP, null,
                        List.of("A", "B", "C"), null, null));

        EditPlan result = validatorWith(Renderer.HYBRID, false).validateAndRepair(plan, 4, null, List.of());

        assertThat(result.shots()).allMatch(s -> s.type() != ShotType.DIALOGUE_2UP && s.type() != ShotType.DIALOGUE_3UP);
    }

    private Scene scene(boolean hasCode, List<SceneSpeaker> speakers) {
        return new Scene(speakers, List.of(), new ScreenRegion(0, 0, 1, 1), List.of(), hasCode, FaceTracks.empty());
    }

    private EditPlan plan(Shot... shots) {
        return new EditPlan(1, "spring", List.of(shots), List.of());
    }

    private Shot shot(double in, double out, ShotBlock block, String headline, String subline, List<String> lines,
            List<String> logos, String imageQuery) {
        return new Shot(in, out, block, headline, subline, lines, logos, imageQuery, null, null, null, null, null,
                null, null);
    }
}
