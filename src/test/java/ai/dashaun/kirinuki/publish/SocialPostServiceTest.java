package ai.dashaun.kirinuki.publish;

import static ai.dashaun.kirinuki.account.Workspace.LEGACY_WORKSPACE_ID;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClientResponseException;

import ai.dashaun.kirinuki.config.KirinukiSocialProperties;
import ai.dashaun.kirinuki.content.ClipContent;
import ai.dashaun.kirinuki.content.YouTubeVariant;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.video.Video;
import ai.dashaun.kirinuki.video.VideoRepository;
import tools.jackson.databind.json.JsonMapper;

class SocialPostServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void records_the_provider_post_after_a_successful_job() throws Exception {
        Fixture fixture = new Fixture();
        when(fixture.publisher.publish(org.mockito.ArgumentMatchers.any()))
                .thenReturn(new SocialPublication("post-id", "https://example.com/post-id"));

        fixture.service.process(fixture.job.getId());

        verify(fixture.jobs).complete(fixture.job.getId(),
                new SocialPublication("post-id", "https://example.com/post-id"));
    }

    @Test
    void schedules_only_transient_provider_failures_for_retry() throws Exception {
        Fixture fixture = new Fixture();
        when(fixture.publisher.publish(org.mockito.ArgumentMatchers.any())).thenThrow(new RestClientResponseException(
                "down", HttpStatus.SERVICE_UNAVAILABLE, "Service Unavailable", null, null, null));

        fixture.service.process(fixture.job.getId());

        verify(fixture.jobs).fail(eq(fixture.job.getId()), contains("503"), eq(true));
        verify(fixture.jobs, org.mockito.Mockito.never()).complete(any(), any());
    }

    private static <T> T any() {
        return org.mockito.ArgumentMatchers.any();
    }

    private class Fixture {
        final PublishJobService jobs = mock(PublishJobService.class);
        final SocialConnectionRepository connections = mock(SocialConnectionRepository.class);
        final SocialConnectionService connectionService = mock(SocialConnectionService.class);
        final VideoRepository videos = mock(VideoRepository.class);
        final SocialPublisher publisher = mock(SocialPublisher.class);
        final SocialPostService service;
        final PublishJob job;

        Fixture() throws Exception {
            UUID id = UUID.randomUUID();
            Instant now = Instant.now();
            Video video = new Video(id, LEGACY_WORKSPACE_ID, "source", "https://example.com", "Title", 60, null,
                    PipelineStatus.READY_TO_PUBLISH, now, null);
            SocialConnection connection = new SocialConnection(UUID.randomUUID(), LEGACY_WORKSPACE_ID,
                    SocialPlatform.YOUTUBE, "channel", "Channel", "encrypted", null, now.plusSeconds(3600), "scope",
                    false, now, now);
            Path source = tempDir.resolve("clip.mp4");
            Files.writeString(source, "video");
            ClipContent content = new ClipContent(1, "Summary", List.of(), List.of(),
                    List.of(new YouTubeVariant("YouTube", "Title", "Description", List.of())));
            job = new PublishJob(UUID.randomUUID(), LEGACY_WORKSPACE_ID, id, 1, SocialPlatform.YOUTUBE,
                    connection.getId(), source.toString(), new JsonMapper().writeValueAsString(content), PublishStatus.QUEUED,
                    null, now, 0, null, null, null, "encrypted-media", now, now);
            KirinukiSocialProperties properties = new Binder(new MapConfigurationPropertySource(Map.of()))
                    .bindOrCreate("kirinuki.social", KirinukiSocialProperties.class);
            when(publisher.platform()).thenReturn(SocialPlatform.YOUTUBE);
            service = new SocialPostService(jobs, connections, connectionService, videos, new JsonMapper(),
                    mock(SocialTokenCipher.class), properties, List.of(publisher));
            when(jobs.claim(job.getId())).thenReturn(true);
            when(jobs.get(job.getId())).thenReturn(job);
            when(videos.findById(id)).thenReturn(Optional.of(video));
            when(connections.findById(connection.getId())).thenReturn(Optional.of(connection));
            when(connectionService.accessToken(connection.getId())).thenReturn("access-token");
        }
    }
}
