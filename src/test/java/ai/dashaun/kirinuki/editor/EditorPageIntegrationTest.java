package ai.dashaun.kirinuki.editor;

import static ai.dashaun.kirinuki.account.Workspace.LEGACY_WORKSPACE_ID;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import ai.dashaun.kirinuki.AbstractIntegrationTest;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.video.Video;

class EditorPageIntegrationTest extends AbstractIntegrationTest {

    @Test
    void should_render_the_editor_workspace_from_the_clip_route() {
        UUID videoId = videoRepository.save(new Video(UUID.randomUUID(), LEGACY_WORKSPACE_ID, "dQw4w9WgXcQ",
                "https://youtu.be/dQw4w9WgXcQ", "Editor page", 120, "creator",
                PipelineStatus.READY_FOR_REVIEW, Instant.now(), null)).getId();

        String page = client.get().uri("/videos/{videoId}/clips/{clipIndex}/editor", videoId, 2)
                .exchange().expectStatus().isOk().expectBody(String.class).returnResult().getResponseBody();

        assertThat(page).contains("Draft preview", "Version history", "Project assets", "+ Outro")
                .contains("data-clip-index=\"2\"", "/js/color-picker.js", "/js/editor.js", "/css/editor.css");
    }
}
