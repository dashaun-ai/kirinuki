package ai.dashaun.kirinuki.common;

import java.util.UUID;

import org.springframework.http.HttpStatus;

public class VideoNotCancellableException extends KirinukiException {

    public VideoNotCancellableException(UUID videoId) {
        super(HttpStatus.CONFLICT, "Download cannot be cancelled",
                "Video " + videoId + " does not have an active download");
    }
}
