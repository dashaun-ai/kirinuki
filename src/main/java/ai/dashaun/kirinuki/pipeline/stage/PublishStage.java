package ai.dashaun.kirinuki.pipeline.stage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.common.KirinukiException;
import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;
import ai.dashaun.kirinuki.pipeline.Artifacts;
import ai.dashaun.kirinuki.pipeline.PipelineStage;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.publish.PublishJob;
import ai.dashaun.kirinuki.publish.PublishableClip;
import ai.dashaun.kirinuki.publish.PublishableClipFactory;
import ai.dashaun.kirinuki.publish.PublishableClipFactory.PreparedClip;
import ai.dashaun.kirinuki.publish.Publisher;
import ai.dashaun.kirinuki.publish.SocialPostService;
import ai.dashaun.kirinuki.storage.StorageService;
import ai.dashaun.kirinuki.video.Video;
import tools.jackson.databind.ObjectMapper;

@Component
class PublishStage implements PipelineStage {

    private final StorageService storageService;
    private final KirinukiPipelineProperties properties;
    private final Publisher publisher;
    private final ObjectMapper objectMapper;
    private final PublishableClipFactory clipFactory;
    private final SocialPostService socialPostService;

    PublishStage(StorageService storageService, KirinukiPipelineProperties properties, Publisher publisher,
            ObjectMapper objectMapper, PublishableClipFactory clipFactory, SocialPostService socialPostService) {
        this.storageService = storageService;
        this.properties = properties;
        this.publisher = publisher;
        this.objectMapper = objectMapper;
        this.clipFactory = clipFactory;
        this.socialPostService = socialPostService;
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
        Path publishDirectory = Path.of(properties.publish().directory()).resolve(videoId);
        List<PreparedClip> prepared = clipFactory.approved(video, publishDirectory);
        List<PublishableClip> clips = prepared.stream().map(PreparedClip::clip).toList();
        publisher.publish(video, clips, target);
        List<PublishJob> socialJobs = socialPostService.automatic(video, prepared);
        writeManifest(target, clips, socialJobs);
    }

    private void writeManifest(Path target, List<PublishableClip> clips, List<PublishJob> jobs) {
        Map<String, List<SocialResult>> social = new LinkedHashMap<>();
        for (PublishJob job : jobs) {
            social.computeIfAbsent(job.getPlatform().displayName(), ignored -> new ArrayList<>())
                    .add(new SocialResult(job.getClipIndex(), job.getStatus().name(), job.getPostId(), job.getPostUrl()));
        }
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

    private record SocialResult(int clipIndex, String status, String postId, String postUrl) {
    }
}
