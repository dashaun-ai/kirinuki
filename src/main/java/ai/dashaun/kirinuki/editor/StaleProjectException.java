package ai.dashaun.kirinuki.editor;

import java.util.UUID;

import org.springframework.http.HttpStatus;

import ai.dashaun.kirinuki.common.KirinukiException;

public class StaleProjectException extends KirinukiException {

    public StaleProjectException(UUID videoId, int clipIndex) {
        super(HttpStatus.CONFLICT, "Project changed",
                "Editor project for video " + videoId + " clip " + clipIndex + " changed. Reload before saving.");
    }
}
