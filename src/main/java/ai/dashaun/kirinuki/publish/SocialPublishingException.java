package ai.dashaun.kirinuki.publish;

import org.springframework.http.HttpStatus;

import ai.dashaun.kirinuki.common.KirinukiException;

public class SocialPublishingException extends KirinukiException {

    public SocialPublishingException(String message) {
        super(HttpStatus.BAD_REQUEST, "Social publishing", message);
    }

    public SocialPublishingException(String message, Throwable cause) {
        super(HttpStatus.BAD_REQUEST, "Social publishing", message, cause);
    }
}
