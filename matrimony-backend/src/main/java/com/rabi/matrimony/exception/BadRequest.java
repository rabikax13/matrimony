package com.rabi.matrimony.exception;

import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Map;

public final class BadRequest extends ApiFailure {
    public BadRequest(String code, String message) {
        super(HttpStatus.BAD_REQUEST, code, message);
    }

    public BadRequest(String code, String message, Map<String, List<String>> fields) {
        super(HttpStatus.BAD_REQUEST, code, message, fields);
    }
}
