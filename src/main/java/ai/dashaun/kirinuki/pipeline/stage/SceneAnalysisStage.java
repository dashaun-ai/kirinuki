package ai.dashaun.kirinuki.pipeline.stage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.springframework.resilience.annotation.ConcurrencyLimit;
import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.candidate.TranscriptReader;
import ai.dashaun.kirinuki.candidate.Word;
import ai.dashaun.kirinuki.common.KirinukiException;
import ai.dashaun.kirinuki.pipeline.Artifacts;
import ai.dashaun.kirinuki.pipeline.PipelineStage;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.storage.StorageService;
import ai.dashaun.kirinuki.video.Video;
import ai.dashaun.kirinuki.vision.FaceTrack;
import ai.dashaun.kirinuki.vision.FaceTracks;
import ai.dashaun.kirinuki.vision.Scene;
import ai.dashaun.kirinuki.vision.SceneSpeaker;
import ai.dashaun.kirinuki.vision.ScreenAnalysis;
import ai.dashaun.kirinuki.vision.SpeakerActivity;
import ai.dashaun.kirinuki.vision.SpeakerTracker;
import ai.dashaun.kirinuki.vision.VisualFeatures;
import ai.dashaun.kirinuki.vision.VisualFeaturesReader;
import tools.jackson.databind.ObjectMapper;

@Component
class SceneAnalysisStage implements PipelineStage {

    private final StorageService storageService;
    private final SpeakerTracker speakerTracker;
    private final TranscriptReader transcriptReader;
    private final VisualFeaturesReader visualFeaturesReader;
    private final ObjectMapper objectMapper;

    SceneAnalysisStage(StorageService storageService, SpeakerTracker speakerTracker, TranscriptReader transcriptReader,
            VisualFeaturesReader visualFeaturesReader, ObjectMapper objectMapper) {
        this.storageService = storageService;
        this.speakerTracker = speakerTracker;
        this.transcriptReader = transcriptReader;
        this.visualFeaturesReader = visualFeaturesReader;
        this.objectMapper = objectMapper;
    }

    @Override
    public String artifact() {
        return Artifacts.SCENE;
    }

    @Override
    public PipelineStatus status() {
        return PipelineStatus.SCENE_ANALYSIS;
    }

    @Override
    @ConcurrencyLimit(1)
    public void run(Video video) {
        String videoId = video.getId().toString();
        VisualFeatures visual = visualFeaturesReader.read(storageService.resolve(videoId, Artifacts.VISUAL_FEATURES));
        FaceTracks faces = visual.faces();
        List<Word> words = transcriptReader.readWords(storageService.resolve(videoId, Artifacts.TRANSCRIPT));
        List<SpeakerActivity> speakers = speakerTracker.track(faces, words, 0.0, video.getDurationSeconds());
        ScreenAnalysis screen = visual.screen();
        Scene scene = new Scene(buildSpeakers(faces), speakers, screen.screenRegion(), screen.screenChanges(),
                screen.hasCode(), faces);
        write(scene, storageService.temporaryFor(videoId, Artifacts.SCENE));
    }

    private List<SceneSpeaker> buildSpeakers(FaceTracks faces) {
        return faces.tracks().stream()
                .map(track -> new SceneSpeaker(String.valueOf(track.id()), "track-" + track.id()))
                .toList();
    }

    private void write(Scene scene, Path target) {
        try {
            Files.writeString(target, objectMapper.writeValueAsString(scene));
        } catch (IOException exception) {
            throw new KirinukiException("Could not write scene to " + target, exception);
        }
    }
}
