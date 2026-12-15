package ai.dashaun.kirinuki.account;

import org.springframework.http.HttpStatus;

import ai.dashaun.kirinuki.common.KirinukiException;

public class SignupException extends KirinukiException {

    public SignupException(String detail) {
        super(HttpStatus.BAD_REQUEST, "Could not create account", detail);
    }
}
