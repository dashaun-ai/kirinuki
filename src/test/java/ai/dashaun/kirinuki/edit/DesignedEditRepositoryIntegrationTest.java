package ai.dashaun.kirinuki.edit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import ai.dashaun.kirinuki.AbstractIntegrationTest;

class DesignedEditRepositoryIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private DesignedEditRepository repository;

    @Test
    void should_persist_and_find_by_video_and_clip_index() {
        UUID videoId = UUID.randomUUID();
        videoRepository.save(new ai.dashaun.kirinuki.video.Video(videoId, ai.dashaun.kirinuki.account.Workspace.LEGACY_WORKSPACE_ID,
                "dQw4w9WgXcQ",
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ", "Test", 60, "channel",
                ai.dashaun.kirinuki.pipeline.PipelineStatus.READY_FOR_REVIEW, Instant.now(), null));
        DesignedEdit edit = new DesignedEdit(UUID.randomUUID(), videoId, 1, DesignedEditStatus.QUEUED, null, null,
                Instant.now(), Instant.now());

        repository.save(edit);

        assertThat(repository.findByVideoIdAndClipIndex(videoId, 1)).isPresent();
        assertThat(repository.findByVideoIdOrderByClipIndex(videoId)).hasSize(1);
    }
}
