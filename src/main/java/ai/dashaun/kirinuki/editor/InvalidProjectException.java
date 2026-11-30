package ai.dashaun.kirinuki.editor;

import org.springframework.http.HttpStatus;

import ai.dashaun.kirinuki.common.KirinukiException;

public class InvalidProjectException extends KirinukiException {

    public InvalidProjectException(String message) {
        super(HttpStatus.BAD_REQUEST, "Invalid editor project", message);
    }
}
