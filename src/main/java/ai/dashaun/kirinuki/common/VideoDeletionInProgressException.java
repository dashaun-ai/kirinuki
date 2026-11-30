package ai.dashaun.kirinuki.common;

import java.util.UUID;

import org.springframework.http.HttpStatus;

public class VideoDeletionInProgressException extends KirinukiException {

    public VideoDeletionInProgressException(UUID videoId) {
        super(HttpStatus.CONFLICT, "Video is still processing",
                "Video " + videoId + " cannot be deleted while its pipeline is running");
    }
}
