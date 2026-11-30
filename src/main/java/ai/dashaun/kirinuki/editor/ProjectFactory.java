package ai.dashaun.kirinuki.editor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.candidate.TranscriptReader;
import ai.dashaun.kirinuki.candidate.Word;
import ai.dashaun.kirinuki.common.KirinukiException;
import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;
import ai.dashaun.kirinuki.edit.EditPlan;
import ai.dashaun.kirinuki.edit.Shot;
import ai.dashaun.kirinuki.edit.ShotBlock;
import ai.dashaun.kirinuki.pipeline.Artifacts;
import ai.dashaun.kirinuki.render.CaptionCue;
import ai.dashaun.kirinuki.render.CaptionStyle;
import ai.dashaun.kirinuki.scoring.ScoredCandidate;
import ai.dashaun.kirinuki.storage.StorageService;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Component
public class ProjectFactory {

    private final StorageService storageService;
    private final ObjectMapper objectMapper;
    private final TranscriptReader transcriptReader;
    private final KirinukiPipelineProperties properties;

    public ProjectFactory(StorageService storageService, ObjectMapper objectMapper, TranscriptReader transcriptReader,
            KirinukiPipelineProperties properties) {
        this.storageService = storageService;
        this.objectMapper = objectMapper;
        this.transcriptReader = transcriptReader;
        this.properties = properties;
    }

    public ProjectDocument create(UUID videoId, int clipIndex) {
        ScoredCandidate scored = scored(videoId, clipIndex);
        double sourceStart = scored.candidate().start();
        double sourceDuration = scored.candidate().end() - sourceStart;
        EditPlan plan = plans(videoId).stream().filter(item -> item.clipIndex() == clipIndex).findFirst()
                .orElse(null);
        List<Shot> sourceShots = plan == null || plan.shots() == null || plan.shots().isEmpty()
                ? List.of(new Shot(0, sourceDuration, ShotBlock.SOURCE, null, null, null, null, null, null, null, null,
                        null, null, null, null))
                : plan.shots();
        List<Shot> shots = new ArrayList<>();
        for (Shot shot : sourceShots) {
            shots.add(copy(shot, UUID.randomUUID().toString(), shot.in(), shot.out(), shot.in()));
        }
        double duration = shots.stream().mapToDouble(Shot::out).max().orElse(sourceDuration);
        String theme = plan == null ? properties.edit().theme() : plan.theme();
        KirinukiPipelineProperties.Render render = properties.render();
        CaptionStyle style = new CaptionStyle(true, render.captionTemplate(), render.subtitleUppercase(),
                render.subtitleSize(), render.subtitleMarginBottom(), render.wordsPerCaption(), "bottom");
        List<Word> words = transcriptReader.readWords(storageService.resolve(videoId.toString(), Artifacts.TRANSCRIPT));
        List<CaptionCue> captions = captions(words, sourceStart, sourceStart + sourceDuration,
                render.wordsPerCaption());
        return new ProjectDocument(sourceStart, sourceDuration, duration, theme, shots, captions, style,
                new AudioMix(1.0, 0.0, null));
    }

    public ScoredCandidate scored(UUID videoId, int clipIndex) {
        List<ScoredCandidate> scored = read(storageService.resolve(videoId.toString(), Artifacts.SCORED),
                new TypeReference<List<ScoredCandidate>>() {
                });
        if (clipIndex < 1 || clipIndex > scored.size()) {
            throw new ProjectNotFoundException(videoId, clipIndex);
        }
        return scored.get(clipIndex - 1);
    }

    public EditPlan toPlan(ProjectDocument document, int clipIndex) {
        List<Shot> shots = document.shots().stream()
                .map(shot -> shot.withCaptions(document.captions(), document.captionStyle())
                        .withInheritedFraming(document.framing()))
                .toList();
        return new EditPlan(clipIndex, document.theme(), shots, List.of());
    }

    private List<CaptionCue> captions(List<Word> words, double start, double end, int wordsPerCaption) {
        List<Word> selected = words.stream().filter(word -> word.end() > start && word.start() < end).toList();
        List<CaptionCue> cues = new ArrayList<>();
        int size = Math.max(1, wordsPerCaption);
        for (int index = 0; index < selected.size(); index += size) {
            List<Word> group = selected.subList(index, Math.min(index + size, selected.size()));
            String text = group.stream().map(Word::text).reduce("", String::concat).strip();
            if (!text.isBlank()) {
                cues.add(new CaptionCue(UUID.randomUUID().toString(), group.getFirst().start(), group.getLast().end(),
                        text));
            }
        }
        return cues;
    }

    private Shot copy(Shot shot, String id, double in, double out, double sourceIn) {
        return new Shot(id, in, out, shot.block(), shot.headline(), shot.subline(), shot.lines(), shot.logos(),
                shot.imageQuery(), shot.zoom(), shot.transition(), shot.type(), shot.speaker(), shot.speakers(),
                shot.kinetic(), shot.focus(), sourceIn, null, null);
    }

    private List<EditPlan> plans(UUID videoId) {
        Path path = storageService.resolve(videoId.toString(), Artifacts.EDIT_PLANS);
        if (!Files.exists(path)) {
            return List.of();
        }
        return read(path, new TypeReference<List<EditPlan>>() {
        });
    }

    private <T> T read(Path path, TypeReference<T> type) {
        try {
            return objectMapper.readValue(Files.readString(path), type);
        } catch (IOException exception) {
            throw new KirinukiException("Could not read editor source artifact " + path, exception);
        }
    }
}
