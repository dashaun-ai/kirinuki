package ai.dashaun.kirinuki.publish;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.common.ClipReviewNotFoundException;
import ai.dashaun.kirinuki.common.KirinukiException;
import ai.dashaun.kirinuki.content.ClipContent;
import ai.dashaun.kirinuki.content.PlatformVariant;
import ai.dashaun.kirinuki.editor.EditorExportService;
import ai.dashaun.kirinuki.pipeline.Artifacts;
import ai.dashaun.kirinuki.render.Clip;
import ai.dashaun.kirinuki.review.ClipReview;
import ai.dashaun.kirinuki.review.ClipReviewRepository;
import ai.dashaun.kirinuki.review.ReviewStatus;
import ai.dashaun.kirinuki.storage.StorageService;
import ai.dashaun.kirinuki.video.Video;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Component
public class PublishableClipFactory {

    private final ClipReviewRepository reviewRepository;
    private final StorageService storageService;
    private final ObjectMapper objectMapper;
    private final EditorExportService editorExportService;

    public PublishableClipFactory(ClipReviewRepository reviewRepository, StorageService storageService,
            ObjectMapper objectMapper, EditorExportService editorExportService) {
        this.reviewRepository = reviewRepository;
        this.storageService = storageService;
        this.objectMapper = objectMapper;
        this.editorExportService = editorExportService;
    }

    public List<PreparedClip> approved(Video video, Path publishDirectory) {
        Map<Integer, Clip> clips = clipsByIndex(video.getId());
        return reviewRepository.findByVideoIdAndStatusOrderByClipIndex(video.getId(), ReviewStatus.APPROVED).stream()
                .map(review -> prepare(video, review, clips, publishDirectory)).toList();
    }

    public PreparedClip approved(Video video, int clipIndex, Path publishDirectory) {
        ClipReview review = reviewRepository.findByVideoIdAndClipIndex(video.getId(), clipIndex)
                .filter(item -> item.getStatus() == ReviewStatus.APPROVED)
                .orElseThrow(() -> new ClipReviewNotFoundException(video.getId(), clipIndex));
        return prepare(video, review, clipsByIndex(video.getId()), publishDirectory);
    }

    private PreparedClip prepare(Video video, ClipReview review, Map<Integer, Clip> clips, Path publishDirectory) {
        Clip clip = clips.get(review.getClipIndex());
        if (clip == null) {
            throw new KirinukiException("No rendered clip for approved index " + review.getClipIndex());
        }
        Path original = storageService.resolve(video.getId().toString(),
                Artifacts.CLIP_DIRECTORY + "/" + clip.video());
        Path source = editorExportService.currentForPublish(video.getId(), review.getClipIndex()).orElse(original);
        ClipContent content = objectMapper.readValue(review.getContent(), ClipContent.class);
        PublishableClip publishable = new PublishableClip(review.getClipIndex(), content.summary(),
                content.platforms().stream().map(PlatformVariant::platform).toList(), source,
                publishDirectory.resolve(clip.video()));
        return new PreparedClip(publishable, content);
    }

    private Map<Integer, Clip> clipsByIndex(UUID videoId) {
        Path clipsFile = storageService.resolve(videoId.toString(), Artifacts.CLIPS);
        try {
            List<Clip> clips = objectMapper.readValue(Files.readString(clipsFile), new TypeReference<List<Clip>>() {
            });
            return clips.stream().collect(Collectors.toMap(Clip::index, clip -> clip));
        } catch (IOException exception) {
            throw new KirinukiException("Could not read clips manifest " + clipsFile, exception);
        }
    }

    public record PreparedClip(PublishableClip clip, ClipContent content) {
    }
}
