package ai.dashaun.kirinuki.common;

import org.springframework.http.HttpStatus;
import org.springframework.util.unit.DataSize;

public class InsufficientStorageException extends KirinukiException {

    public InsufficientStorageException(long usableBytes, long requiredBytes) {
        super(HttpStatus.INSUFFICIENT_STORAGE, "Insufficient storage",
                "Storage has %s available; at least %s must remain free before starting a new video. "
                        .formatted(DataSize.ofBytes(usableBytes), DataSize.ofBytes(requiredBytes))
                        + "Delete unused videos or free disk space, then try again.");
    }
}
