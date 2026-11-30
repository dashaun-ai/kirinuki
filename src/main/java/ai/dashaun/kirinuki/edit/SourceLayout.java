package ai.dashaun.kirinuki.edit;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.candidate.Word;
import ai.dashaun.kirinuki.common.ProcessRunner;
import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;
import ai.dashaun.kirinuki.media.FfmpegClient;
import ai.dashaun.kirinuki.render.SubtitleWriter;
import ai.dashaun.kirinuki.vision.Scene;

@Component
class SourceLayout implements LayoutRenderer {

    private final KirinukiPipelineProperties properties;
    private final ProcessRunner processRunner;
    private final SubtitleWriter subtitleWriter;
    private final FrameComposer frameComposer;

    SourceLayout(KirinukiPipelineProperties properties, ProcessRunner processRunner, SubtitleWriter subtitleWriter,
            FrameComposer frameComposer) {
        this.properties = properties;
        this.processRunner = processRunner;
        this.subtitleWriter = subtitleWriter;
        this.frameComposer = frameComposer;
    }

    @Override
    public boolean supports(ShotType type) {
        return type == null || type == ShotType.SPEAKER;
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

        boolean headline = shot.headline() != null && !shot.headline().isBlank();
        FrameComposer.Composition composition = frameComposer.compose("0:v", shot, scene, subtitles, render.width(),
                render.height(), shotStart, headline ? "framed" : "vout");
        String filter = composition.filter();
        if (headline) {
            String boldFont = fontfile(properties.edit().boldFontPath());
            if (boldFont != null) {
                filter += ";[framed]drawtext=fontfile='%s':text='%s':x=(w-text_w)/2:y=140:fontsize=72:fontcolor=white:borderw=4:bordercolor=black,format=yuv420p[vout]"
                        .formatted(FfmpegClient.escapeFilterPath(Path.of(boldFont)), escapeDrawtext(shot.headline()));
            } else {
                filter += ";[framed]format=yuv420p[vout]";
            }
        }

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

    private String fontfile(String configured) {
        if (configured != null && !configured.isBlank()) {
            Path path = Path.of(configured);
            if (path.toFile().exists()) {
                return path.toAbsolutePath().toString();
            }
        }
        return null;
    }

    private String escapeDrawtext(String text) {
        return text
                .replace("\\", "\\\\")
                .replace("'", "\\'")
                .replace(":", "\\:")
                .replace("%", "\\%")
                .replace("\n", " ");
    }
}
