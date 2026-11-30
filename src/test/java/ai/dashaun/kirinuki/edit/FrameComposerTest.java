package ai.dashaun.kirinuki.edit;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;
import ai.dashaun.kirinuki.render.FramingStyle;
import ai.dashaun.kirinuki.render.SubtitleWriter;
import ai.dashaun.kirinuki.vision.FaceSample;
import ai.dashaun.kirinuki.vision.FaceTrack;
import ai.dashaun.kirinuki.vision.FaceTracks;
import ai.dashaun.kirinuki.vision.Scene;

class FrameComposerTest {

    private static final Path SUBTITLES = Path.of("/tmp/captions.ass");

    private final KirinukiPipelineProperties properties = new Binder(new MapConfigurationPropertySource(Map.of()))
            .bindOrCreate("kirinuki.pipeline", KirinukiPipelineProperties.class);
    private final FrameComposer composer = new FrameComposer(new SubtitleWriter(properties));

    @Test
    void should_default_to_blur_fill_when_no_speaker_can_be_detected() {
        FrameComposer.Composition composition = composer.compose(shot("auto"), null, SUBTITLES, 1080, 1920, 0);

        assertThat(composition.filter()).contains("split=2[bg_source][fg]", "boxblur=6:2")
                .contains("force_original_aspect_ratio=decrease")
                .doesNotContain("pad=");
        assertThat(composition.backgroundInput()).isFalse();
    }

    @Test
    void should_not_crop_code_even_when_faces_are_available() {
        Scene scene = scene(true);

        FrameComposer.Composition composition = composer.compose(shot("auto"), scene, SUBTITLES, 1080, 1920, 100);

        assertThat(composition.filter()).contains("boxblur").doesNotContain("crop=iw*");
    }

    @Test
    void should_crop_an_auto_speaker_shot_around_the_detected_face() {
        FrameComposer.Composition composition = composer.compose(shot("auto"), scene(false), SUBTITLES, 1080, 1920,
                100);

        assertThat(composition.filter()).contains("crop=iw*0.333333:ih*1.000000:iw*0.333333:ih*0.000000")
                .doesNotContain("boxblur");
    }

    @Test
    void should_use_a_gradient_brand_background() {
        Shot shot = shot("brand");

        FrameComposer.Composition composition = composer.compose(shot, null, SUBTITLES, 1080, 1920, 0);

        assertThat(composition.filter()).contains("gradients=s=1080x1920:c0=0x101210:c1=0x253321")
                .contains("subtitles=");
        assertThat(composition.backgroundInput()).isFalse();
    }

    @Test
    void should_request_an_uploaded_background_input() {
        Shot shot = shot("brand").withFraming(style("brand").withMode("brand"));
        FramingStyle framing = new FramingStyle("brand", "image", "#101210", "#253321", "/tmp/background.png", 1.0,
                .5, 18);
        shot = shot.withFraming(framing);

        FrameComposer.Composition composition = composer.compose(shot, null, SUBTITLES, 1080, 1920, 0);

        assertThat(composition.backgroundInput()).isTrue();
        assertThat(composition.filter()).startsWith("[1:v]scale=1080:1920");
    }

    @Test
    void should_leave_a_caption_region_in_split_layout() {
        FrameComposer.Composition composition = composer.compose(shot("split"), null, SUBTITLES, 1080, 1920, 0);

        assertThat(composition.filter()).contains("scale=994:1190", "overlay=(W-w)/2:153.600000");
    }

    @Test
    void should_apply_a_manual_crop_region() {
        Shot shot = shot("manual").withFocus(new Region(.1, .2, .5, .6));

        FrameComposer.Composition composition = composer.compose(shot, null, SUBTITLES, 1080, 1920, 0);

        assertThat(composition.filter()).contains("crop=iw*0.500000:ih*0.600000:iw*0.100000:ih*0.200000");
    }

    private Shot shot(String mode) {
        Shot shot = new Shot(0, 5, ShotBlock.SOURCE, null, null, null, null, null, 1.0, null, ShotType.SPEAKER,
                null, null, null, null);
        return shot.withFraming(style(mode));
    }

    private FramingStyle style(String mode) {
        return new FramingStyle(mode, "gradient", "#101210", "#253321", null, 1.0, .5, 18);
    }

    private Scene scene(boolean hasCode) {
        FaceTrack track = new FaceTrack(1, List.of(new FaceSample(100, 960, 540, 200, 200, 0)));
        return new Scene(List.of(), List.of(), null, List.of(), hasCode, new FaceTracks(1920, 1080, List.of(track)));
    }
}
