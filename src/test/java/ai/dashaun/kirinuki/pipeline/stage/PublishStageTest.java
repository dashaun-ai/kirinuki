package ai.dashaun.kirinuki.pipeline.stage;

import static ai.dashaun.kirinuki.account.Workspace.LEGACY_WORKSPACE_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;
import ai.dashaun.kirinuki.content.ClipContent;
import ai.dashaun.kirinuki.content.TikTokVariant;
import ai.dashaun.kirinuki.pipeline.Artifacts;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.publish.PublishJob;
import ai.dashaun.kirinuki.publish.PublishStatus;
import ai.dashaun.kirinuki.publish.PublishableClip;
import ai.dashaun.kirinuki.publish.PublishableClipFactory;
import ai.dashaun.kirinuki.publish.PublishableClipFactory.PreparedClip;
import ai.dashaun.kirinuki.publish.Publisher;
import ai.dashaun.kirinuki.publish.SocialPlatform;
import ai.dashaun.kirinuki.publish.SocialPostService;
import ai.dashaun.kirinuki.storage.StorageService;
import ai.dashaun.kirinuki.video.Video;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class PublishStageTest {

    private static final UUID VIDEO_ID = UUID.fromString("11111111-2222-3333-4444-555555555555");

    @Mock
    private StorageService storageService;
    @Mock
    private KirinukiPipelineProperties properties;
    @Mock
    private Publisher publisher;
    @Mock
    private PublishableClipFactory clipFactory;
    @Mock
    private SocialPostService socialPostService;

    private final ObjectMapper objectMapper = new JsonMapper();
    private PublishStage stage;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        stage = new PublishStage(storageService, properties, publisher, objectMapper, clipFactory, socialPostService);
    }

    @Test
    void publishes_only_approved_clips_supplied_by_the_factory() throws Exception {
        Path manifest = tempDir.resolve("published.part.json");
        Path source = tempDir.resolve("clip-1.mp4");
        Path publishDirectory = tempDir.resolve("published").resolve(VIDEO_ID.toString());
        when(properties.publish()).thenReturn(new KirinukiPipelineProperties.Publish(tempDir.resolve("published").toString(), true));
        when(storageService.temporaryFor(VIDEO_ID.toString(), Artifacts.PUBLISHED)).thenReturn(manifest);
        when(clipFactory.approved(any(), eq(publishDirectory))).thenReturn(List.of(prepared(source, publishDirectory)));
        when(socialPostService.automatic(any(), any())).thenReturn(List.of());

        stage.run(video());

        ArgumentCaptor<List<PublishableClip>> captor = ArgumentCaptor.forClass(List.class);
        verify(publisher).publish(any(), captor.capture(), eq(manifest));
        assertThat(captor.getValue()).hasSize(1);
        assertThat(captor.getValue().getFirst().summary()).isEqualTo("first summary");
        assertThat(captor.getValue().getFirst().target()).isEqualTo(publishDirectory.resolve("clip-1.mp4"));
    }

    @Test
    void writes_empty_manifest_when_publishing_is_disabled() throws Exception {
        Path manifest = tempDir.resolve("published.part.json");
        when(properties.publish()).thenReturn(new KirinukiPipelineProperties.Publish(tempDir.toString(), false));
        when(storageService.temporaryFor(VIDEO_ID.toString(), Artifacts.PUBLISHED)).thenReturn(manifest);

        stage.run(video());

        verify(publisher, never()).publish(any(), any(), any());
        verify(clipFactory, never()).approved(any(), any());
        assertThat(manifest).hasContent("[]");
    }

    @Test
    void queues_connected_auto_publishers_and_records_their_jobs() throws Exception {
        Path manifest = tempDir.resolve("published.part.json");
        Path source = tempDir.resolve("clip-1.mp4");
        Path publishDirectory = tempDir.resolve("published").resolve(VIDEO_ID.toString());
        List<PreparedClip> clips = List.of(prepared(source, publishDirectory));
        when(properties.publish()).thenReturn(new KirinukiPipelineProperties.Publish(tempDir.resolve("published").toString(), true));
        when(storageService.temporaryFor(VIDEO_ID.toString(), Artifacts.PUBLISHED)).thenReturn(manifest);
        when(clipFactory.approved(any(), eq(publishDirectory))).thenReturn(clips);
        when(socialPostService.automatic(any(), eq(clips))).thenReturn(List.of(job()));

        stage.run(video());

        assertThat(objectMapper.readTree(Files.readString(manifest)).path("social").path("TikTok").get(0)
                .path("status").asText()).isEqualTo("QUEUED");
    }

    private PreparedClip prepared(Path source, Path publishDirectory) {
        ClipContent content = new ClipContent(1, "first summary", List.of(), List.of(),
                List.of(new TikTokVariant("TikTok", "caption", "hook", List.of())));
        return new PreparedClip(new PublishableClip(1, content.summary(), List.of("TikTok"), source,
                publishDirectory.resolve("clip-1.mp4")), content);
    }

    private PublishJob job() {
        Instant now = Instant.now();
        return new PublishJob(UUID.randomUUID(), LEGACY_WORKSPACE_ID, VIDEO_ID, 1, SocialPlatform.TIKTOK,
                UUID.randomUUID(), tempDir.resolve("clip-1.mp4").toString(), "{}", PublishStatus.QUEUED, null, now, 0,
                null, null, null, "encrypted", now, now);
    }

    private Video video() {
        return new Video(VIDEO_ID, LEGACY_WORKSPACE_ID, "abc123", "https://example.com", "Test", 10, null,
                PipelineStatus.READY_TO_PUBLISH, Instant.now(), null);
    }
}
