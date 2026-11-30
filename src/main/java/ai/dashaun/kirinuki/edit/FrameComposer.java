package ai.dashaun.kirinuki.edit;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.render.FramingStyle;
import ai.dashaun.kirinuki.render.SubtitleWriter;
import ai.dashaun.kirinuki.vision.FaceSample;
import ai.dashaun.kirinuki.vision.FaceTrack;
import ai.dashaun.kirinuki.vision.Scene;

@Component
public class FrameComposer {

    private final SubtitleWriter subtitleWriter;

    public FrameComposer(SubtitleWriter subtitleWriter) {
        this.subtitleWriter = subtitleWriter;
    }

    public Composition compose(Shot shot, Scene scene, Path subtitles, int width, int height, double shotStart) {
        return compose("0:v", shot, scene, subtitles, width, height, shotStart, "vout");
    }

    public Composition compose(String input, Shot shot, Scene scene, Path subtitles, int width, int height,
            double shotStart, String output) {
        FramingStyle style = shot.framing() == null ? FramingStyle.defaults() : shot.framing();
        String mode = resolvedMode(shot, scene, style, shotStart);
        String subtitlesFilter = subtitleWriter.filter(subtitles, shot.captionStyle());
        if (mode.equals("smart-crop") || mode.equals("manual")) {
            String filter = cropFilter(input, shot, scene, width, height, mode, shotStart)
                    + ",setsar=1," + subtitlesFilter + ",format=yuv420p[" + output + "]";
            return new Composition(filter, false);
        }

        boolean split = mode.equals("split");
        boolean blurred = mode.equals("blur-fill");
        double scale = style.foregroundScale() * zoom(shot);
        int frameWidth = even(width * (split ? 0.92 : 1.0) * scale);
        int frameHeight = even(height * (split ? 0.62 : 1.0) * scale);
        StringBuilder filter = new StringBuilder();
        boolean backgroundInput = !blurred && style.background().equals("image");
        if (blurred) {
            int blurWidth = Math.max(2, width / 8);
            int blurHeight = Math.max(2, height / 8);
            filter.append('[').append(input).append("]split=2[bg_source][fg];");
            filter.append("[bg_source]scale=").append(blurWidth).append(':').append(blurHeight)
                    .append(":force_original_aspect_ratio=increase,crop=").append(blurWidth).append(':')
                    .append(blurHeight).append(',');
            if (style.blurStrength() > 0) {
                filter.append("boxblur=").append(Math.max(1, style.blurStrength() / 3)).append(":2,");
            }
            filter.append("scale=").append(width).append(':').append(height).append("[bg];");
        } else {
            filter.append(background(style, width, height));
            filter.append('[').append(input).append("]scale=").append(frameWidth).append(':').append(frameHeight)
                    .append(":force_original_aspect_ratio=decrease,setsar=1[fg];");
        }
        if (blurred) {
            filter.append("[fg]scale=").append(frameWidth).append(':').append(frameHeight)
                    .append(":force_original_aspect_ratio=decrease,setsar=1[f];");
        } else {
            filter.append("[fg]null[f];");
        }
        String x = "(W-w)/2";
        String y = split
                ? number(height * 0.08) + "+(" + number(height * 0.62) + "-h)*" + number(style.verticalPosition())
                : "(H-h)*" + number(style.verticalPosition());
        filter.append("[bg][f]overlay=").append(x).append(':').append(y).append(":shortest=1,")
                .append(subtitlesFilter).append(",format=yuv420p[").append(output).append(']');
        return new Composition(filter.toString(), backgroundInput);
    }

    private String background(FramingStyle style, int width, int height) {
        String dimensions = width + ":" + height;
        if (style.background().equals("image")) {
            return "[1:v]scale=" + dimensions + ":force_original_aspect_ratio=increase,crop=" + dimensions
                    + ",setsar=1[bg];";
        }
        if (style.background().equals("gradient")) {
            return "gradients=s=" + width + "x" + height + ":c0=" + color(style.backgroundColor()) + ":c1="
                    + color(style.backgroundEndColor()) + ":x0=0:y0=0:x1=0:y1=" + height + "[bg];";
        }
        return "color=c=" + color(style.backgroundColor()) + ":s=" + width + "x" + height + "[bg];";
    }

    private String cropFilter(String input, Shot shot, Scene scene, int width, int height, String mode,
            double shotStart) {
        Optional<Region> region = mode.equals("manual") ? Optional.ofNullable(shot.focus()) : smartRegion(shot, scene,
                width, height, shotStart);
        StringBuilder filter = new StringBuilder("[" + input + "]");
        if (region.isPresent()) {
            Region value = zoom(region.get(), zoom(shot));
            filter.append("crop=iw*").append(number(value.w())).append(":ih*").append(number(value.h()))
                    .append(":iw*").append(number(value.x())).append(":ih*").append(number(value.y())).append(',');
        }
        return filter.append("scale=").append(width).append(':').append(height)
                .append(":force_original_aspect_ratio=increase,crop=").append(width).append(':').append(height)
                .toString();
    }

    private Optional<Region> smartRegion(Shot shot, Scene scene, int width, int height, double shotStart) {
        if (scene == null || scene.faceTracks().frameWidth() <= 0 || scene.faceTracks().frameHeight() <= 0) {
            return Optional.empty();
        }
        double from = shotStart;
        double to = from + shot.duration();
        List<FaceTrack> tracks = scene.faceTracks().tracks();
        FaceTrack track = scene.activeSpeaker(from).flatMap(scene::faceTrack)
                .orElseGet(() -> tracks.stream().max((left, right) -> Double.compare(area(left, from, to),
                        area(right, from, to))).orElse(null));
        if (track == null) {
            return Optional.empty();
        }
        List<FaceSample> samples = track.samples().stream().filter(sample -> sample.t() >= from && sample.t() <= to)
                .toList();
        if (samples.isEmpty()) {
            return Optional.empty();
        }
        double cx = samples.stream().mapToDouble(FaceSample::cx).average().orElse(0);
        double cy = samples.stream().mapToDouble(FaceSample::cy).average().orElse(0);
        double faceWidth = samples.stream().mapToDouble(FaceSample::width).average().orElse(0);
        double faceHeight = samples.stream().mapToDouble(FaceSample::height).average().orElse(0);
        double frameWidth = scene.faceTracks().frameWidth();
        double frameHeight = scene.faceTracks().frameHeight();
        double aspect = width / (double) height;
        double cropWidth = faceWidth * 3.2;
        double cropHeight = cropWidth / aspect;
        if (cropHeight < faceHeight * 3.2) {
            cropHeight = faceHeight * 3.2;
            cropWidth = cropHeight * aspect;
        }
        cropWidth = Math.min(frameWidth, cropWidth);
        cropHeight = Math.min(frameHeight, cropHeight);
        double x = clamp(cx - cropWidth / 2, 0, frameWidth - cropWidth);
        double y = clamp(cy - cropHeight * 0.4, 0, frameHeight - cropHeight);
        return Optional.of(new Region(x / frameWidth, y / frameHeight, cropWidth / frameWidth,
                cropHeight / frameHeight));
    }

    private String resolvedMode(Shot shot, Scene scene, FramingStyle style, double shotStart) {
        if (!style.mode().equals("auto")) {
            return style.mode();
        }
        if (shot.focus() != null) {
            return "manual";
        }
        if (shot.type() == ShotType.CODE || shot.type() == ShotType.MIXED || scene != null && scene.hasCode()) {
            return "blur-fill";
        }
        if ((shot.type() == null || shot.type() == ShotType.SPEAKER)
                && smartRegion(shot, scene, 9, 16, shotStart).isPresent()) {
            return "smart-crop";
        }
        return "blur-fill";
    }

    private Region zoom(Region region, double zoom) {
        double width = Math.min(1, region.w() / zoom);
        double height = Math.min(1, region.h() / zoom);
        double centerX = region.x() + region.w() / 2;
        double centerY = region.y() + region.h() / 2;
        return new Region(clamp(centerX - width / 2, 0, 1 - width), clamp(centerY - height / 2, 0, 1 - height),
                width, height);
    }

    private double area(FaceTrack track, double from, double to) {
        return track.samples().stream().filter(sample -> sample.t() >= from && sample.t() <= to)
                .mapToDouble(sample -> sample.width() * sample.height()).sum();
    }

    private double zoom(Shot shot) {
        return shot.zoom() == null ? 1 : shot.zoom();
    }

    private int even(double value) {
        return Math.max(2, (int) Math.round(value / 2) * 2);
    }

    private double clamp(double value, double minimum, double maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private String number(double value) {
        return String.format(Locale.ROOT, "%.6f", value);
    }

    private String color(String value) {
        return "0x" + value.substring(1);
    }

    public record Composition(String filter, boolean backgroundInput) {
    }
}
