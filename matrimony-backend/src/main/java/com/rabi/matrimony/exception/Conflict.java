package com.rabi.matrimony.exception;

import org.springframework.http.HttpStatus;

public final class Conflict extends ApiFailure {
    public Conflict(String code, String message) {
        super(HttpStatus.CONFLICT, code, message);
    }
}
