package ai.dashaun.kirinuki.common;

import org.springframework.http.HttpStatus;

public class ProcessCancelledException extends KirinukiException {

    public ProcessCancelledException(String tool) {
        super(HttpStatus.CONFLICT, "Process cancelled", tool + " was cancelled");
    }
}
