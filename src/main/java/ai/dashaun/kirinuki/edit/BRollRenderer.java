package ai.dashaun.kirinuki.edit;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.candidate.Word;
import ai.dashaun.kirinuki.common.ProcessRunner;
import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;
import ai.dashaun.kirinuki.media.FfmpegClient;
import ai.dashaun.kirinuki.render.SubtitleWriter;

@Component
public class BRollRenderer {

    private final ProcessRunner processRunner;
    private final SubtitleWriter subtitleWriter;

    public BRollRenderer(ProcessRunner processRunner, SubtitleWriter subtitleWriter) {
        this.processRunner = processRunner;
        this.subtitleWriter = subtitleWriter;
    }

    public Path render(Shot shot, Path asset, List<Word> words, double shotStart, double duration, Path output,
            KirinukiPipelineProperties properties) {
        String binary = properties.media().binary();
        Path subtitles = output.resolveSibling(output.getFileName() + ".ass");
        subtitleWriter.write(words, shotStart, shotStart + duration, subtitles, shot.captions(), shot.captionStyle());
        List<String> command = new ArrayList<>(List.of(binary,
                "-y",
                "-hide_banner",
                "-nostats"));
        boolean image = isImage(asset);
        if (image) {
            command.addAll(List.of("-loop", "1", "-framerate", "30"));
        } else {
            command.addAll(List.of("-stream_loop", "-1"));
        }
        command.addAll(List.of(
                "-i", asset.toString(),
                "-f", "lavfi",
                "-i", "anullsrc=channel_layout=mono:sample_rate=48000",
                "-t", String.valueOf(duration),
                "-filter_complex", verticalFilter(shot, image, duration, properties, subtitles),
                "-map", "[vout]",
                "-map", "1:a",
                "-c:v", "libx264",
                "-preset", properties.render().preset(),
                "-crf", String.valueOf(properties.render().crf()),
                "-c:a", "aac",
                "-b:a", "128k",
                "-ar", "48000",
                "-r", "30",
                "-pix_fmt", "yuv420p",
                "-shortest",
                output.toString()));
        processRunner.run(binary, command, properties.media().timeout());
        return output;
    }

    private String verticalFilter(Shot shot, boolean image, double duration,
            KirinukiPipelineProperties properties, Path subtitles) {
        KirinukiPipelineProperties.Render render = properties.render();
        int width = render.width();
        int height = render.height();
        int blurWidth = Math.max(2, width / 8);
        int blurHeight = Math.max(2, height / 8);
        double configuredZoom = shot.zoom() != null && shot.zoom() > 1 ? shot.zoom() : render.zoom();
        int zoomed = Math.max(width, (int) Math.round(width * configuredZoom / 2) * 2);
        String frameCount = String.format(Locale.ROOT, "%.3f", Math.max(0.1, duration) * 30);
        String source = image
                ? "[0:v]scale=1920:1080:force_original_aspect_ratio=decrease,"
                        + "pad=1920:1080:(ow-iw)/2:(oh-ih)/2,"
                        + "zoompan=z='min(1.0+0.08*on/" + frameCount + ",1.08)':x='(iw-iw/zoom)*0.45':"
                        + "y='(ih-ih/zoom)*0.45':d=1:s=1920x1080:fps=30[v0];[v0]"
                : "[0:v]";
        return (source + "split=2[bg][fg];"
                + "[bg]scale=%d:%d:force_original_aspect_ratio=increase,crop=%d:%d,boxblur=8:2,scale=%d:%d[b];"
                + "[fg]scale=%d:-2,crop=%d:ih:(iw-%d)/2:0[f];"
                + "[b][f]overlay=(W-w)/2:(H-h)/2,setsar=1,subtitles=%s,format=yuv420p[vout]")
                        .formatted(blurWidth, blurHeight, blurWidth, blurHeight, width, height,
                                zoomed, width, width, FfmpegClient.escapeFilterPath(subtitles));
    }

    private boolean isImage(Path asset) {
        String filename = asset.getFileName().toString().toLowerCase(Locale.ROOT);
        return filename.endsWith(".jpg") || filename.endsWith(".jpeg") || filename.endsWith(".png")
                || filename.endsWith(".webp");
    }
}
