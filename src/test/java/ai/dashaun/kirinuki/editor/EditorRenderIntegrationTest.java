package ai.dashaun.kirinuki.editor;

import static ai.dashaun.kirinuki.account.Workspace.LEGACY_WORKSPACE_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;

import ai.dashaun.kirinuki.AbstractIntegrationTest;
import ai.dashaun.kirinuki.candidate.Candidate;
import ai.dashaun.kirinuki.common.ProcessRunner;
import ai.dashaun.kirinuki.common.ToolNotAvailableException;
import ai.dashaun.kirinuki.edit.EditPlan;
import ai.dashaun.kirinuki.edit.Shot;
import ai.dashaun.kirinuki.edit.ShotBlock;
import ai.dashaun.kirinuki.pipeline.Artifacts;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.render.CaptionCue;
import ai.dashaun.kirinuki.scoring.CandidateScore;
import ai.dashaun.kirinuki.scoring.ScoredCandidate;
import ai.dashaun.kirinuki.storage.StorageService;
import ai.dashaun.kirinuki.video.Video;
import tools.jackson.databind.ObjectMapper;

class EditorRenderIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private EditorProjectService projectService;

    @Autowired
    private StorageService storageService;

    @Autowired
    private EditorAssetService assetService;

    @Autowired
    private ObjectMapper objectMapper;

    private UUID videoId;
    private boolean mediaAvailable;

    @BeforeEach
    void seedArtifacts() throws IOException {
        authenticateTestWorkspace();
        videoId = videoRepository.save(new Video(UUID.randomUUID(), LEGACY_WORKSPACE_ID, "dQw4w9WgXcQ",
                "https://youtu.be/dQw4w9WgXcQ", "Real editor render", 20, "creator",
                PipelineStatus.READY_FOR_REVIEW, Instant.now(), null)).getId();
        writeArtifact(Artifacts.SCORED, List.of(new ScoredCandidate(new Candidate(1, 0, 10, 0, 2, "hello world"),
                new CandidateScore(8, 8, 8, 8, List.of(), "reason"), 80)));
        writeArtifact(Artifacts.EDIT_PLANS, List.of(new EditPlan(1, "spring", List.of(sourceShot(0, 5), sourceShot(5, 10)),
                List.of())));
        Files.writeString(storageService.prepareFor(videoId.toString(), Artifacts.TRANSCRIPT), """
                {"segments":[{"words":[
                {"word":" Hello","start":0.0,"end":0.5},
                {"word":" world","start":0.5,"end":1.0},
                {"word":" again","start":5.0,"end":5.5}
                ]}]}""");
        mediaAvailable = createSource();
    }

    @Test
    void should_render_and_decode_a_manually_reordered_project_without_changing_the_original_plan() throws Exception {
        assumeTrue(mediaAvailable, "ffmpeg not available");
        ProjectResponse initial = projectService.get(videoId, 1);
        String originalPlan = Files.readString(storageService.resolve(videoId.toString(), Artifacts.EDIT_PLANS));
        ProjectDocument document = reversed(initial.document());
        List<CaptionCue> captions = new ArrayList<>(document.captions());
        captions.set(0, new CaptionCue(captions.getFirst().id(), captions.getFirst().start(), captions.getFirst().end(),
                "Edited caption"));
        document = new ProjectDocument(document.sourceStart(), document.sourceDuration(), document.duration(),
                document.theme(), document.shots(), captions, document.captionStyle(), document.audio());
        ProjectResponse saved = projectService.save(videoId, 1, new SaveProjectRequest(initial.revision(), document));

        projectService.render(videoId, 1);
        awaitReady(saved.revision());

        Path output = projectService.exportPath(videoId, 1, saved.revision());
        assertThat(output).isRegularFile();
        assertThat(probeDuration(output)).isBetween(9.0, 10.2);
        new ProcessRunner(io.micrometer.observation.ObservationRegistry.create()).run("ffmpeg", List.of("ffmpeg", "-v", "error", "-i", output.toString(), "-f", "null", "-"),
                Duration.ofMinutes(1));
        assertThat(Files.readString(storageService.resolve(videoId.toString(), Artifacts.EDIT_PLANS)))
                .isEqualTo(originalPlan);
    }

    @Test
    void should_append_a_custom_outro_after_the_complete_source_clip() throws Exception {
        assumeTrue(mediaAvailable, "ffmpeg not available");
        ProjectResponse initial = projectService.get(videoId, 1);
        Shot source = new Shot("source", 0, 10, ShotBlock.SOURCE, null, null, null, null, null, 1.0, null,
                ai.dashaun.kirinuki.edit.ShotType.SPEAKER, null, null, null, null, 0.0, null, null);
        Shot outro = new Shot("outro", 10, 12.5, ShotBlock.OUTRO, "Follow for more", "@springofficehours",
                null, null, null, 1.0, null, ai.dashaun.kirinuki.edit.ShotType.SPEAKER, null, null, null, null, 0.0,
                null, null);
        ProjectDocument document = new ProjectDocument(initial.document().sourceStart(), initial.document().sourceDuration(),
                12.5, initial.document().theme(), List.of(source, outro), initial.document().captions(),
                initial.document().captionStyle(), initial.document().audio());
        ProjectResponse saved = projectService.save(videoId, 1, new SaveProjectRequest(initial.revision(), document));

        projectService.render(videoId, 1);
        awaitReady(saved.revision());

        Path output = projectService.exportPath(videoId, 1, saved.revision());
        assertThat(output).isRegularFile();
        assertThat(probeDuration(output)).isBetween(12.0, 12.7);
        new ProcessRunner(io.micrometer.observation.ObservationRegistry.create()).run("ffmpeg", List.of("ffmpeg", "-v", "error", "-i", output.toString(), "-f", "null", "-"),
                Duration.ofMinutes(1));
    }

    @Test
    void should_render_uploaded_video_broll_with_captions_and_music() throws Exception {
        assumeTrue(mediaAvailable, "ffmpeg not available");
        AssetResponse videoAsset = assetService.upload(videoId,
                new MockMultipartFile("file", "broll.mp4", "video/mp4", createVideoAsset()));
        AssetResponse musicAsset = assetService.upload(videoId,
                new MockMultipartFile("file", "music.wav", "audio/wav", createMusicAsset()));
        ProjectResponse initial = projectService.get(videoId, 1);
        List<Shot> shots = new ArrayList<>(initial.document().shots());
        Shot second = shots.get(1);
        shots.set(1, new Shot(second.id(), second.in(), second.out(), ShotBlock.IMAGE, null, null, null, null,
                "asset:" + videoAsset.name(), null, null, null, null, null, null, second.focus(), second.sourceIn(),
                null, null));
        List<CaptionCue> captions = new ArrayList<>(initial.document().captions());
        captions.add(new CaptionCue("broll-caption", 5.6, 6.4, "B-roll caption"));
        AudioMix audio = new AudioMix(1.0, 0.25, "asset:" + musicAsset.name());
        ProjectDocument document = new ProjectDocument(initial.document().sourceStart(), initial.document().sourceDuration(),
                initial.document().duration(), initial.document().theme(), shots, captions,
                initial.document().captionStyle(), audio);
        ProjectResponse saved = projectService.save(videoId, 1, new SaveProjectRequest(initial.revision(), document));

        projectService.render(videoId, 1);
        awaitReady(saved.revision());

        Path output = projectService.exportPath(videoId, 1, saved.revision());
        assertThat(output).isRegularFile();
        assertThat(probeDuration(output)).isBetween(9.0, 10.2);
        new ProcessRunner(io.micrometer.observation.ObservationRegistry.create()).run("ffmpeg", List.of("ffmpeg", "-v", "error", "-i", output.toString(), "-f", "null", "-"),
                Duration.ofMinutes(1));
    }

    private boolean createSource() {
        Path source = storageService.prepareFor(videoId.toString(), Artifacts.SOURCE);
        try {
            new ProcessRunner(io.micrometer.observation.ObservationRegistry.create()).run("ffmpeg", List.of("ffmpeg", "-y", "-hide_banner", "-nostats",
                    "-f", "lavfi", "-i", "testsrc=duration=10:size=640x360:rate=30",
                    "-f", "lavfi", "-i", "sine=frequency=1000:duration=10",
                    "-c:v", "libx264", "-preset", "ultrafast", "-crf", "28", "-c:a", "aac",
                    "-pix_fmt", "yuv420p", source.toString()), Duration.ofMinutes(1));
            return true;
        } catch (ToolNotAvailableException exception) {
            return false;
        }
    }

    private byte[] createVideoAsset() throws IOException {
        Path asset = storageService.prepareFor(videoId.toString(), "test-broll.mp4");
        new ProcessRunner(io.micrometer.observation.ObservationRegistry.create()).run("ffmpeg", List.of("ffmpeg", "-y", "-hide_banner", "-nostats",
                "-f", "lavfi", "-i", "testsrc=duration=0.25:size=320x180:rate=30",
                "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p", asset.toString()),
                Duration.ofMinutes(1));
        return Files.readAllBytes(asset);
    }

    private byte[] createMusicAsset() throws IOException {
        Path asset = storageService.prepareFor(videoId.toString(), "test-music.wav");
        new ProcessRunner(io.micrometer.observation.ObservationRegistry.create()).run("ffmpeg", List.of("ffmpeg", "-y", "-hide_banner", "-nostats",
                "-f", "lavfi", "-i", "sine=frequency=440:duration=0.4", "-c:a", "pcm_s16le", asset.toString()),
                Duration.ofMinutes(1));
        return Files.readAllBytes(asset);
    }

    private ProjectDocument reversed(ProjectDocument document) {
        List<Shot> shots = new ArrayList<>(document.shots());
        Collections.reverse(shots);
        List<Shot> normalized = new ArrayList<>();
        double cursor = 0;
        for (Shot shot : shots) {
            normalized.add(new Shot(shot.id(), cursor, cursor + shot.duration(), shot.block(), shot.headline(),
                    shot.subline(), shot.lines(), shot.logos(), shot.imageQuery(), shot.zoom(), shot.transition(),
                    shot.type(), shot.speaker(), shot.speakers(), shot.kinetic(), shot.focus(), shot.sourceIn(), null,
                    null));
            cursor += shot.duration();
        }
        return new ProjectDocument(document.sourceStart(), document.sourceDuration(), document.duration(),
                document.theme(), normalized, document.captions(), document.captionStyle(), document.audio());
    }

    private Shot sourceShot(double in, double out) {
        return new Shot(in, out, ShotBlock.SOURCE, null, null, null, null, null, null, null, null, null, null, null,
                null);
    }

    private double probeDuration(Path path) {
        String output = new ProcessRunner(io.micrometer.observation.ObservationRegistry.create()).run("ffprobe", List.of("ffprobe", "-v", "error", "-show_entries",
                "format=duration", "-of", "csv=p=0", path.toString()), Duration.ofMinutes(1));
        return Double.parseDouble(output.strip());
    }

    private void awaitReady(long revision) throws InterruptedException {
        for (int attempt = 0; attempt < 2400; attempt++) {
            ClipProject project = clipProjectRepository.findByVideoIdAndClipIndex(videoId, 1).orElseThrow();
            if (project.getStatus() == ProjectRenderStatus.READY && project.getRevision() == revision) {
                return;
            }
            if (project.getStatus() == ProjectRenderStatus.FAILED) {
                throw new AssertionError(project.getLastError());
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Editor render did not complete");
    }

    private void writeArtifact(String artifact, Object value) throws IOException {
        Files.writeString(storageService.prepareFor(videoId.toString(), artifact), objectMapper.writeValueAsString(value));
    }
}
