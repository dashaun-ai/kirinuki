package ai.dashaun.kirinuki.edit;

import static ai.dashaun.kirinuki.account.Workspace.LEGACY_WORKSPACE_ID;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.dashaun.kirinuki.AbstractIntegrationTest;
import ai.dashaun.kirinuki.config.KirinukiStorageProperties;
import ai.dashaun.kirinuki.pipeline.Artifacts;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.storage.StorageService;
import ai.dashaun.kirinuki.video.Video;

class DesignedEditRecoveryIntegrationTest extends AbstractIntegrationTest {

    @TempDir
    Path root;

    @Test
    void should_mark_an_interrupted_designed_edit_retryable_and_remove_its_untrusted_output() throws Exception {
        Video video = video();
        DesignedEdit edit = edit(video, DesignedEditStatus.RENDERING);
        Path output = output(video, 1);
        Files.createDirectories(output.getParent());
        Files.writeString(output, "partial");
        Path segments = output.resolveSibling("designed.mp4.segments");
        Files.createDirectories(segments);
        Files.writeString(segments.resolve("shot-000.mp4"), "partial segment");

        recovery().recoverInterruptedRenders();

        assertThat(designedEditRepository.findById(edit.getId())).get()
                .extracting(DesignedEdit::getStatus).isEqualTo(DesignedEditStatus.FAILED);
        assertThat(output).doesNotExist();
        assertThat(segments).doesNotExist();
    }

    @Test
    void should_preserve_a_ready_designed_edit_and_its_output() throws Exception {
        Video video = video();
        DesignedEdit edit = edit(video, DesignedEditStatus.READY);
        Path output = output(video, 1);
        Files.createDirectories(output.getParent());
        Files.writeString(output, "complete");

        recovery().recoverInterruptedRenders();

        assertThat(designedEditRepository.findById(edit.getId())).get()
                .extracting(DesignedEdit::getStatus).isEqualTo(DesignedEditStatus.READY);
        assertThat(output).hasContent("complete");
    }

    private DesignedEditRecovery recovery() {
        return new DesignedEditRecovery(designedEditRepository,
                new StorageService(new KirinukiStorageProperties(root)));
    }

    private DesignedEdit edit(Video video, DesignedEditStatus status) {
        Instant now = Instant.now();
        return designedEditRepository.save(new DesignedEdit(UUID.randomUUID(), video.getId(), 1, status, null, null,
                now, now));
    }

    private Path output(Video video, int clipIndex) {
        return root.resolve(video.getId().toString()).resolve(Artifacts.DESIGNED_DIRECTORY)
                .resolve("clip-" + clipIndex).resolve("designed.mp4");
    }

    private Video video() {
        String id = UUID.randomUUID().toString().substring(0, 11);
        return videoRepository.save(new Video(UUID.randomUUID(), LEGACY_WORKSPACE_ID, id, "https://youtu.be/" + id, "A talk", 840,
                "your_javaguy", PipelineStatus.READY_FOR_REVIEW, Instant.now(), null));
    }
}
