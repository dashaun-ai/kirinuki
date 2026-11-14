package ai.dashaun.kirinuki.pipeline.stage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.candidate.TranscriptReader;
import ai.dashaun.kirinuki.candidate.Word;
import ai.dashaun.kirinuki.common.KirinukiException;
import ai.dashaun.kirinuki.pipeline.Artifacts;
import ai.dashaun.kirinuki.pipeline.PipelineStage;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.storage.StorageService;
import ai.dashaun.kirinuki.video.Video;
import ai.dashaun.kirinuki.vision.FaceTracks;
import ai.dashaun.kirinuki.vision.SpeakerDiarizer;
import ai.dashaun.kirinuki.vision.SpeakerSegments;
import tools.jackson.databind.ObjectMapper;

@Component
class SpeakerDiarizationStage implements PipelineStage {

    private final StorageService storageService;
    private final SpeakerDiarizer speakerDiarizer;
    private final TranscriptReader transcriptReader;
    private final ObjectMapper objectMapper;

    SpeakerDiarizationStage(StorageService storageService, SpeakerDiarizer speakerDiarizer,
            TranscriptReader transcriptReader, ObjectMapper objectMapper) {
        this.storageService = storageService;
        this.speakerDiarizer = speakerDiarizer;
        this.transcriptReader = transcriptReader;
        this.objectMapper = objectMapper;
    }

    @Override
    public String artifact() {
        return Artifacts.SPEAKER_SEGMENTS;
    }

    @Override
    public PipelineStatus status() {
        return PipelineStatus.SCENE_ANALYSIS;
    }

    @Override
    public void run(Video video) {
        String videoId = video.getId().toString();
        FaceTracks faces = readFaces(storageService.resolve(videoId, Artifacts.FACES));
        List<Word> words = transcriptReader.readWords(storageService.resolve(videoId, Artifacts.TRANSCRIPT));
        SpeakerSegments segments = speakerDiarizer.diarize(faces.tracks(), words);
        write(segments, storageService.temporaryFor(videoId, Artifacts.SPEAKER_SEGMENTS));
    }

    private FaceTracks readFaces(Path source) {
        try {
            return objectMapper.readValue(Files.readString(source), FaceTracks.class);
        } catch (IOException exception) {
            throw new KirinukiException("Could not read faces from " + source, exception);
        }
    }

    private void write(SpeakerSegments segments, Path target) {
        try {
            Files.writeString(target, objectMapper.writeValueAsString(segments));
        } catch (IOException exception) {
            throw new KirinukiException("Could not write speaker segments to " + target, exception);
        }
    }
}
