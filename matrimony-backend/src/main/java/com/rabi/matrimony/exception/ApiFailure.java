package com.rabi.matrimony.exception;

import com.rabi.matrimony.dto.response.ApiError;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Map;

public class ApiFailure extends RuntimeException {
    private final HttpStatus status;
    private final ApiError error;

    public ApiFailure(HttpStatus status, String code, String message) {
        this(status, code, message, Map.of());
    }

    protected ApiFailure(HttpStatus status, String code, String message, Map<String, List<String>> fields) {
        super(message);
        this.status = status;
        this.error = new ApiError(code, message, fields);
    }

    public HttpStatus status() {
        return status;
    }

    public ApiError error() {
        return error;
    }
}
