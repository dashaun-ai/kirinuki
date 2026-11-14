package ai.dashaun.kirinuki.vision;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.candidate.Word;

@Component
public class SpeakerDiarizer {

    private static final double PRESENCE_TOLERANCE = 1.0;

    public SpeakerSegments diarize(List<FaceTrack> tracks, List<Word> words) {
        if (tracks.isEmpty() || words.isEmpty()) {
            return SpeakerSegments.empty();
        }
        List<Cluster> clusters = cluster(tracks);
        if (clusters.isEmpty()) {
            return SpeakerSegments.empty();
        }

        List<SpeakerSegment> segments = new ArrayList<>();
        MutableSegment current = null;
        Cluster previous = null;
        for (Word word : words.stream().sorted(Comparator.comparingDouble(Word::start)).toList()) {
            Cluster active = activeCluster(clusters, word);
            if (active == null) {
                active = previous;
            }
            if (active == null) {
                continue;
            }
            previous = active;
            double motion = nearestSample(active, (word.start() + word.end()) / 2.0).motion();
            if (current != null && current.cluster == active) {
                current.end = word.end();
                current.motionSum += motion;
                current.wordCount++;
            } else {
                if (current != null) {
                    segments.add(current.toSegment());
                }
                current = new MutableSegment(word.start(), word.end(), active, motion);
            }
        }
        if (current != null) {
            segments.add(current.toSegment());
        }
        return new SpeakerSegments(segments);
    }

    private List<Cluster> cluster(List<FaceTrack> tracks) {
        List<TrackCentroid> centroids = tracks.stream()
                .filter(track -> !track.samples().isEmpty())
                .map(TrackCentroid::new)
                .toList();
        double averageWidth = centroids.stream().mapToDouble(TrackCentroid::width).average().orElse(0);
        double radius = Math.max(100.0, 1.5 * averageWidth);
        List<Cluster> clusters = new ArrayList<>();
        for (TrackCentroid centroid : centroids) {
            Cluster nearest = null;
            double bestDistance = radius;
            for (Cluster cluster : clusters) {
                double distance = Math.hypot(cluster.cx - centroid.cx, cluster.cy - centroid.cy);
                if (distance < bestDistance) {
                    nearest = cluster;
                    bestDistance = distance;
                }
            }
            if (nearest == null) {
                nearest = new Cluster(clusters.size());
                clusters.add(nearest);
            }
            nearest.add(centroid);
        }
        return clusters;
    }

    private Cluster activeCluster(List<Cluster> clusters, Word word) {
        double time = (word.start() + word.end()) / 2.0;
        Cluster active = null;
        double bestMotion = Double.NEGATIVE_INFINITY;
        for (Cluster cluster : clusters) {
            FaceSample sample = nearestSample(cluster, time);
            if (Math.abs(sample.t() - time) > PRESENCE_TOLERANCE) {
                continue;
            }
            if (sample.motion() > bestMotion) {
                active = cluster;
                bestMotion = sample.motion();
            }
        }
        return active;
    }

    private FaceSample nearestSample(Cluster cluster, double time) {
        return cluster.samples.stream()
                .min(Comparator.comparingDouble(sample -> Math.abs(sample.t() - time)))
                .orElseThrow();
    }

    private static class TrackCentroid {

        private final FaceTrack track;
        private final double cx;
        private final double cy;
        private final double width;

        private TrackCentroid(FaceTrack track) {
            this.track = track;
            this.cx = track.samples().stream().mapToDouble(FaceSample::cx).average().orElse(0);
            this.cy = track.samples().stream().mapToDouble(FaceSample::cy).average().orElse(0);
            this.width = track.samples().stream().mapToDouble(FaceSample::width).average().orElse(0);
        }

        private double width() {
            return width;
        }
    }

    private static class Cluster {

        private final int id;
        private final List<FaceSample> samples = new ArrayList<>();
        private double cx;
        private double cy;
        private int trackCount;

        private Cluster(int id) {
            this.id = id;
        }

        private void add(TrackCentroid centroid) {
            cx = (cx * trackCount + centroid.cx) / (trackCount + 1);
            cy = (cy * trackCount + centroid.cy) / (trackCount + 1);
            trackCount++;
            samples.addAll(centroid.track.samples());
        }
    }

    private static class MutableSegment {

        private final double start;
        private double end;
        private final Cluster cluster;
        private double motionSum;
        private int wordCount = 1;

        private MutableSegment(double start, double end, Cluster cluster, double motion) {
            this.start = start;
            this.end = end;
            this.cluster = cluster;
            this.motionSum = motion;
        }

        private SpeakerSegment toSegment() {
            double confidence = Math.max(0.0, Math.min(1.0, motionSum / wordCount));
            return new SpeakerSegment(start, end, cluster.id, confidence);
        }
    }
}
