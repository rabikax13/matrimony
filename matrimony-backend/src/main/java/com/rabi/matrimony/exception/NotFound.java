package com.rabi.matrimony.exception;

import org.springframework.http.HttpStatus;

public final class NotFound extends ApiFailure {
    public NotFound(String code, String message) {
        super(HttpStatus.NOT_FOUND, code, message);
    }
}
