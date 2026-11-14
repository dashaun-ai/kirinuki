package ai.dashaun.kirinuki.render;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;
import ai.dashaun.kirinuki.media.Silence;

class JumpCutPlannerTest {

    private final JumpCutPlanner planner = new JumpCutPlanner();

    @Test
    void disabled_returns_one_segment() {
        KirinukiPipelineProperties properties = properties(Map.of(
                "kirinuki.pipeline.render.jump-cuts.enabled", "false"));

        List<JumpCutPlanner.Segment> segments = planner.plan(0.0, 10.0,
                List.of(new Silence(3.0, 5.0)), properties);

        assertThat(segments).containsExactly(new JumpCutPlanner.Segment(0.0, 10.0));
    }

    @Test
    void single_silence_creates_two_keep_segments() {
        KirinukiPipelineProperties properties = properties(Map.of(
                "kirinuki.pipeline.render.jump-cuts.enabled", "true",
                "kirinuki.pipeline.render.jump-cuts.min-silence-seconds", "0.1",
                "kirinuki.pipeline.render.jump-cuts.padding-seconds", "0.0"));

        List<JumpCutPlanner.Segment> segments = planner.plan(0.0, 10.0,
                List.of(new Silence(3.0, 5.0)), properties);

        assertThat(segments).containsExactly(
                new JumpCutPlanner.Segment(0.0, 3.0),
                new JumpCutPlanner.Segment(5.0, 10.0));
    }

    @Test
    void short_silences_are_ignored() {
        KirinukiPipelineProperties properties = properties(Map.of(
                "kirinuki.pipeline.render.jump-cuts.enabled", "true",
                "kirinuki.pipeline.render.jump-cuts.min-silence-seconds", "1.0"));

        List<JumpCutPlanner.Segment> segments = planner.plan(0.0, 10.0,
                List.of(new Silence(3.0, 3.5)), properties);

        assertThat(segments).containsExactly(new JumpCutPlanner.Segment(0.0, 10.0));
    }

    @Test
    void padding_is_added_to_cut_regions() {
        KirinukiPipelineProperties properties = properties(Map.of(
                "kirinuki.pipeline.render.jump-cuts.enabled", "true",
                "kirinuki.pipeline.render.jump-cuts.min-silence-seconds", "0.1",
                "kirinuki.pipeline.render.jump-cuts.padding-seconds", "0.2"));

        List<JumpCutPlanner.Segment> segments = planner.plan(0.0, 10.0,
                List.of(new Silence(3.0, 5.0)), properties);

        assertThat(segments).containsExactly(
                new JumpCutPlanner.Segment(0.0, 2.8),
                new JumpCutPlanner.Segment(5.2, 10.0));
    }

    @Test
    void keep_segments_shorter_than_min_keep_are_merged() {
        KirinukiPipelineProperties properties = properties(Map.of(
                "kirinuki.pipeline.render.jump-cuts.enabled", "true",
                "kirinuki.pipeline.render.jump-cuts.min-silence-seconds", "0.1",
                "kirinuki.pipeline.render.jump-cuts.min-keep-seconds", "2.5",
                "kirinuki.pipeline.render.jump-cuts.padding-seconds", "0.0"));

        List<JumpCutPlanner.Segment> segments = planner.plan(0.0, 10.0,
                List.of(new Silence(1.5, 2.0), new Silence(8.0, 8.5)), properties);

        assertThat(segments).containsExactly(new JumpCutPlanner.Segment(0.0, 10.0));
    }

    private KirinukiPipelineProperties properties(Map<String, Object> map) {
        return new Binder(new MapConfigurationPropertySource(map))
                .bindOrCreate("kirinuki.pipeline", KirinukiPipelineProperties.class);
    }
}
