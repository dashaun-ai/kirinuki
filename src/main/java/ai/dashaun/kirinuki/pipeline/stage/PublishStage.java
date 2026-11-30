package ai.dashaun.kirinuki.pipeline.stage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.common.KirinukiException;
import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;
import ai.dashaun.kirinuki.content.ClipContent;
import ai.dashaun.kirinuki.content.PlatformVariant;
import ai.dashaun.kirinuki.editor.EditorExportService;
import ai.dashaun.kirinuki.pipeline.Artifacts;
import ai.dashaun.kirinuki.pipeline.PipelineStage;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.publish.PublishableClip;
import ai.dashaun.kirinuki.publish.Publisher;
import ai.dashaun.kirinuki.publish.SocialPublisher;
import ai.dashaun.kirinuki.render.Clip;
import ai.dashaun.kirinuki.review.ClipReview;
import ai.dashaun.kirinuki.review.ClipReviewRepository;
import ai.dashaun.kirinuki.review.ReviewStatus;
import ai.dashaun.kirinuki.storage.StorageService;
import ai.dashaun.kirinuki.video.Video;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Component
class PublishStage implements PipelineStage {

    private static final Logger log = LoggerFactory.getLogger(PublishStage.class);

    private final StorageService storageService;
    private final ClipReviewRepository clipReviewRepository;
    private final KirinukiPipelineProperties properties;
    private final Publisher publisher;
    private final List<SocialPublisher> socialPublishers;
    private final ObjectMapper objectMapper;
    private final EditorExportService editorExportService;

    PublishStage(StorageService storageService, ClipReviewRepository clipReviewRepository,
            KirinukiPipelineProperties properties, Publisher publisher, List<SocialPublisher> socialPublishers,
            ObjectMapper objectMapper, EditorExportService editorExportService) {
        this.storageService = storageService;
        this.clipReviewRepository = clipReviewRepository;
        this.properties = properties;
        this.publisher = publisher;
        this.socialPublishers = socialPublishers;
        this.objectMapper = objectMapper;
        this.editorExportService = editorExportService;
    }

    @Override
    public PipelineStatus status() {
        return PipelineStatus.READY_TO_PUBLISH;
    }

    @Override
    public String artifact() {
        return Artifacts.PUBLISHED;
    }

    @Override
    public void run(Video video) {
        String videoId = video.getId().toString();
        Path target = storageService.temporaryFor(videoId, Artifacts.PUBLISHED);
        if (!properties.publish().enabled()) {
            writeEmptyManifest(target);
            return;
        }
        List<ClipReview> approved = clipReviewRepository.findByVideoIdAndStatusOrderByClipIndex(video.getId(),
                ReviewStatus.APPROVED);
        Map<Integer, ClipContent> content = approved.stream()
                .collect(Collectors.toMap(ClipReview::getClipIndex, this::readContent));
        Map<Integer, Clip> clips = clipsByIndex(videoId);
        Path publishDir = Path.of(properties.publish().directory()).resolve(videoId);
        List<PublishableClip> publishable = approved.stream()
                .map(row -> toPublishableClip(row, clips, publishDir, content.get(row.getClipIndex())))
                .toList();
        publisher.publish(video, publishable, target);
        Map<String, List<SocialResult>> social = publishSocial(video, publishable, content);
        writeManifest(target, publishable, social);
    }

    private Map<String, List<SocialResult>> publishSocial(Video video, List<PublishableClip> clips,
            Map<Integer, ClipContent> content) {
        Map<String, List<SocialResult>> results = new LinkedHashMap<>();
        for (SocialPublisher socialPublisher : socialPublishers) {
            if (!socialPublisher.enabled()) {
                continue;
            }
            List<SocialResult> platformResults = new ArrayList<>();
            for (PublishableClip clip : clips) {
                if (!clip.platforms().contains(socialPublisher.platform())) {
                    continue;
                }
                String status = "PUBLISHED";
                try {
                    socialPublisher.publish(video, clip, content.get(clip.clipIndex()));
                } catch (RuntimeException exception) {
                    status = "FAILED";
                    log.warn("Could not publish clip {} of video {} to {}", clip.clipIndex(), video.getId(),
                            socialPublisher.platform(), exception);
                }
                platformResults.add(new SocialResult(clip.clipIndex(), status));
            }
            if (!platformResults.isEmpty()) {
                results.put(socialPublisher.platform(), platformResults);
            }
        }
        return results;
    }

    private void writeManifest(Path target, List<PublishableClip> clips, Map<String, List<SocialResult>> social) {
        try {
            Files.writeString(target, objectMapper.writeValueAsString(Map.of("clips", clips, "social", social)));
        } catch (IOException exception) {
            throw new KirinukiException("Could not write publish manifest to " + target, exception);
        }
    }

    private void writeEmptyManifest(Path target) {
        try {
            Files.writeString(target, "[]");
        } catch (IOException exception) {
            throw new KirinukiException("Could not write empty publish manifest to " + target, exception);
        }
    }

    private Map<Integer, Clip> clipsByIndex(String videoId) {
        Path clipsFile = storageService.resolve(videoId, Artifacts.CLIPS);
        try {
            List<Clip> clips = objectMapper.readValue(Files.readString(clipsFile), new TypeReference<List<Clip>>() {
            });
            return clips.stream().collect(Collectors.toMap(Clip::index, clip -> clip));
        } catch (IOException exception) {
            throw new KirinukiException("Could not read clips manifest " + clipsFile, exception);
        }
    }

    private PublishableClip toPublishableClip(ClipReview row, Map<Integer, Clip> clips, Path publishDir,
            ClipContent content) {
        Clip clip = clips.get(row.getClipIndex());
        if (clip == null) {
            throw new KirinukiException("No rendered clip for approved index " + row.getClipIndex());
        }
        Path original = storageService.resolve(row.getVideoId().toString(),
                Artifacts.CLIP_DIRECTORY + "/" + clip.video());
        Path source = editorExportService.currentForPublish(row.getVideoId(), row.getClipIndex()).orElse(original);
        Path target = publishDir.resolve(clip.video());
        return new PublishableClip(row.getClipIndex(), content.summary(),
                content.platforms().stream().map(PlatformVariant::platform).toList(), source, target);
    }

    private ClipContent readContent(ClipReview row) {
        return objectMapper.readValue(row.getContent(), ClipContent.class);
    }

    private record SocialResult(int clipIndex, String status) {
    }
}
