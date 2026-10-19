package io.github.mb8019.warpluck.config;

import org.springframework.http.HttpStatus;

/** 메시지를 그대로 사용자에게 보여줘도 되는 예외 */
public class UserFacingException extends RuntimeException {

    private final HttpStatus status;

    public UserFacingException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public UserFacingException(HttpStatus status, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
