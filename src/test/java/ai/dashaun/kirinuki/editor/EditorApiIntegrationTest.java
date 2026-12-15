package ai.dashaun.kirinuki.editor;

import static ai.dashaun.kirinuki.account.Workspace.LEGACY_WORKSPACE_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import ai.dashaun.kirinuki.AbstractIntegrationTest;
import ai.dashaun.kirinuki.candidate.Candidate;
import ai.dashaun.kirinuki.candidate.Word;
import ai.dashaun.kirinuki.edit.DesignedEditRenderer;
import ai.dashaun.kirinuki.edit.EditPlan;
import ai.dashaun.kirinuki.edit.Shot;
import ai.dashaun.kirinuki.edit.ShotBlock;
import ai.dashaun.kirinuki.pipeline.Artifacts;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.scoring.CandidateScore;
import ai.dashaun.kirinuki.scoring.ScoredCandidate;
import ai.dashaun.kirinuki.storage.StorageService;
import ai.dashaun.kirinuki.video.Video;
import tools.jackson.databind.ObjectMapper;

class EditorApiIntegrationTest extends AbstractIntegrationTest {

    @MockitoBean
    private DesignedEditRenderer renderer;

    @Autowired
    private EditorProjectService projectService;

    @Autowired
    private EditorAssetService assetService;

    @Autowired
    private StorageService storageService;

    @Autowired
    private ObjectMapper objectMapper;

    private UUID videoId;

    @BeforeEach
    void seedArtifacts() throws IOException {
        authenticateTestWorkspace();
        videoId = videoRepository.save(new Video(UUID.randomUUID(), LEGACY_WORKSPACE_ID, "dQw4w9WgXcQ",
                "https://youtu.be/dQw4w9WgXcQ", "Editor test", 840, "your_javaguy",
                PipelineStatus.READY_FOR_REVIEW, Instant.now(), null)).getId();
        writeArtifact(Artifacts.SCORED, List.of(new ScoredCandidate(new Candidate(1, 10, 20, 0, 3, "hello world"),
                new CandidateScore(8, 8, 8, 8, List.of(), "reason"), 80)));
        writeArtifact(Artifacts.EDIT_PLANS, List.of(new EditPlan(1, "spring", List.of(sourceShot(0, 5), sourceShot(5, 10)),
                List.of())));
        Files.writeString(storageService.prepareFor(videoId.toString(), Artifacts.TRANSCRIPT), """
                {"segments":[{"words":[
                {"word":" Hello","start":10.0,"end":10.5},
                {"word":" world","start":10.5,"end":11.0},
                {"word":" again","start":15.0,"end":15.5}
                ]}]}""");
    }

    @Test
    void should_create_an_editable_project_with_source_ranges_and_caption_cues() {
        ProjectResponse response = client.get().uri("/videos/{videoId}/clips/{clipIndex}/editor/project", videoId, 1)
                .exchange().expectStatus().isOk().expectBody(ProjectResponse.class).returnResult().getResponseBody();

        assertThat(response.revision()).isEqualTo(1);
        assertThat(response.document().shots()).extracting(Shot::sourceIn).containsExactly(0.0, 5.0);
        assertThat(response.document().captions()).hasSize(1);
        assertThat(response.sourceUrl()).isEqualTo("/videos/" + videoId + "/source");
    }

    @Test
    void should_save_reordered_source_mappings_and_reject_a_stale_save() {
        ProjectResponse initial = projectService.get(videoId, 1);
        ProjectDocument reordered = reversed(initial.document());

        ProjectResponse saved = save(initial.revision(), reordered);

        assertThat(saved.revision()).isEqualTo(2);
        assertThat(saved.document().shots()).extracting(Shot::sourceIn).containsExactly(5.0, 0.0);
        client.put().uri("/videos/{videoId}/clips/{clipIndex}/editor/project", videoId, 1)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new SaveProjectRequest(initial.revision(), reordered))
                .exchange().expectStatus().isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void should_restore_an_old_revision_as_a_new_version() {
        ProjectResponse initial = projectService.get(videoId, 1);
        ProjectResponse saved = save(initial.revision(), reversed(initial.document()));

        ProjectResponse restored = client.post()
                .uri("/videos/{videoId}/clips/{clipIndex}/editor/revisions/1/restore", videoId, 1)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new RestoreProjectRequest(saved.revision()))
                .exchange().expectStatus().isOk().expectBody(ProjectResponse.class).returnResult().getResponseBody();

        assertThat(restored.revision()).isEqualTo(3);
        assertThat(restored.document().shots()).extracting(Shot::sourceIn).containsExactly(0.0, 5.0);
        assertThat(projectService.revisions(videoId, 1)).extracting(RevisionResponse::revision)
                .containsExactly(3L, 2L, 1L);
    }

    @Test
    void should_upload_and_resolve_editor_assets() {
        MockMultipartFile file = new MockMultipartFile("file", "city.png", "image/png", new byte[]{1, 2, 3});

        AssetResponse asset = assetService.upload(videoId, file);

        assertThat(asset.kind()).isEqualTo("image");
        assertThat(assetService.list(videoId)).extracting(AssetResponse::name).containsExactly(asset.name());
        assertThat(assetService.resolveReference(videoId, "asset:" + asset.name())).isRegularFile();
    }

    @Test
    void should_keep_each_rendered_revision_and_preserve_reordered_source_audio() throws Exception {
        List<EditPlan> renderedPlans = Collections.synchronizedList(new ArrayList<>());
        doAnswer(invocation -> {
            renderedPlans.add(invocation.getArgument(3));
            Path output = invocation.getArgument(5);
            Files.createDirectories(output.getParent());
            Files.write(output, new byte[]{1, 2, 3});
            return null;
        }).when(renderer).render(any(), any(), any(), any(), any(), any(), any(AudioMix.class));

        ProjectResponse initial = projectService.get(videoId, 1);
        projectService.render(videoId, 1);
        awaitReady(1);
        Path first = projectService.exportPath(videoId, 1, 1L);
        ProjectResponse saved = projectService.save(videoId, 1,
                new SaveProjectRequest(initial.revision(), reversed(initial.document())));
        projectService.render(videoId, 1);
        awaitReady(2);
        Path second = projectService.exportPath(videoId, 1, 2L);

        assertThat(first).isRegularFile();
        assertThat(second).isRegularFile();
        assertThat(saved.revision()).isEqualTo(2);
        assertThat(renderedPlans.get(1).shots()).extracting(Shot::sourceIn).containsExactly(5.0, 0.0);
        assertThat(projectService.get(videoId, 1).status()).isEqualTo(ProjectRenderStatus.READY);
    }

    private ProjectResponse save(long revision, ProjectDocument document) {
        return client.put().uri("/videos/{videoId}/clips/{clipIndex}/editor/project", videoId, 1)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new SaveProjectRequest(revision, document))
                .exchange().expectStatus().isOk().expectBody(ProjectResponse.class).returnResult().getResponseBody();
    }

    private ProjectDocument reversed(ProjectDocument document) {
        List<Shot> shots = new ArrayList<>(document.shots());
        Collections.reverse(shots);
        double cursor = 0;
        List<Shot> normalized = new ArrayList<>();
        for (Shot shot : shots) {
            double duration = shot.duration();
            normalized.add(new Shot(shot.id(), cursor, cursor + duration, shot.block(), shot.headline(), shot.subline(),
                    shot.lines(), shot.logos(), shot.imageQuery(), shot.zoom(), shot.transition(), shot.type(),
                    shot.speaker(), shot.speakers(), shot.kinetic(), shot.focus(), shot.sourceIn(), null, null));
            cursor += duration;
        }
        return new ProjectDocument(document.sourceStart(), document.sourceDuration(), document.duration(),
                document.theme(), normalized, document.captions(), document.captionStyle(), document.audio());
    }

    private Shot sourceShot(double in, double out) {
        return new Shot(in, out, ShotBlock.SOURCE, null, null, null, null, null, null, null, null, null, null, null,
                null);
    }

    private void awaitReady(long revision) throws InterruptedException {
        for (int attempt = 0; attempt < 100; attempt++) {
            ClipProject project = clipProjectRepository.findByVideoIdAndClipIndex(videoId, 1).orElseThrow();
            if (project.getStatus() == ProjectRenderStatus.READY && project.getRevision() == revision) {
                return;
            }
            if (project.getStatus() == ProjectRenderStatus.FAILED) {
                throw new AssertionError(project.getLastError());
            }
            Thread.sleep(25);
        }
        throw new AssertionError("Editor render did not complete");
    }

    private void writeArtifact(String artifact, Object value) throws IOException {
        Path path = storageService.prepareFor(videoId.toString(), artifact);
        Files.writeString(path, objectMapper.writeValueAsString(value));
    }
}
