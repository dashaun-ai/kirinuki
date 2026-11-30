package ai.dashaun.kirinuki.edit;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.candidate.Word;
import ai.dashaun.kirinuki.common.ProcessRunner;
import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;
import ai.dashaun.kirinuki.render.SubtitleWriter;
import ai.dashaun.kirinuki.vision.Scene;

@Component
class MixedLayout implements LayoutRenderer {

    private final KirinukiPipelineProperties properties;
    private final ProcessRunner processRunner;
    private final SubtitleWriter subtitleWriter;
    private final FrameComposer frameComposer;

    MixedLayout(KirinukiPipelineProperties properties, ProcessRunner processRunner, SubtitleWriter subtitleWriter,
            FrameComposer frameComposer) {
        this.properties = properties;
        this.processRunner = processRunner;
        this.subtitleWriter = subtitleWriter;
        this.frameComposer = frameComposer;
    }

    @Override
    public boolean supports(ShotType type) {
        return type == ShotType.MIXED;
    }

    @Override
    public void render(Path source, List<Word> words, double clipStart, double clipDuration, Shot shot, Scene scene,
            Path output) {
        double duration = Math.max(0.1, shot.duration());
        double shotStart = clipStart + Math.max(0, shot.sourceInOrDefault());
        double shotEnd = shotStart + duration;
        KirinukiPipelineProperties.Render render = properties.render();

        Path subtitles = output.resolveSibling(output.getFileName() + ".ass");
        subtitleWriter.write(words, shotStart, shotEnd, subtitles, shot.captions(), shot.captionStyle());
        FrameComposer.Composition composition = frameComposer.compose("frame", shot, scene, subtitles, render.width(),
                render.height(), shotStart, "base");
        String filter = "[0:v]split=2[frame][pipbase];" + composition.filter()
                + ";[pipbase]crop=iw/2:ih/2:0:0,scale=" + render.width() / 4 + ":" + render.height() / 4 + "[pip];"
                + "[base][pip]overlay=W-w-40:40,format=yuv420p[vout]";

        String binary = properties.media().binary();
        List<String> command = new ArrayList<>(List.of(binary,
                "-y",
                "-hide_banner",
                "-nostats",
                "-ss", String.valueOf(shotStart),
                "-i", source.toString()));
        if (composition.backgroundInput()) {
            command.addAll(List.of("-loop", "1", "-framerate", "30", "-i", shot.framing().backgroundAsset()));
        }
        command.addAll(List.of(
                "-t", String.valueOf(duration),
                "-filter_complex", filter,
                "-map", "[vout]",
                "-map", "0:a:0?",
                "-c:v", "libx264",
                "-preset", "veryfast",
                "-crf", String.valueOf(render.crf()),
                "-c:a", "aac",
                "-af", "loudnorm=I=-14:TP=-1.5:LRA=11",
                "-b:a", "128k",
                "-ar", "48000",
                "-r", "30",
                "-pix_fmt", "yuv420p",
                output.toString()));
        processRunner.run(binary, command, properties.media().timeout());
    }
}
