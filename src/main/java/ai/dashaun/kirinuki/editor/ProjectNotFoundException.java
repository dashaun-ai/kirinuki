package ai.dashaun.kirinuki.editor;

import java.util.UUID;

import org.springframework.http.HttpStatus;

import ai.dashaun.kirinuki.common.KirinukiException;

public class ProjectNotFoundException extends KirinukiException {

    public ProjectNotFoundException(UUID videoId, int clipIndex) {
        super(HttpStatus.NOT_FOUND, "Editor project not found",
                "No editor project exists for video " + videoId + " clip " + clipIndex);
    }
}
