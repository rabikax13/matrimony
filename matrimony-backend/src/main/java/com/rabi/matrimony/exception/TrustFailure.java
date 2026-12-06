package com.rabi.matrimony.exception;

import com.rabi.matrimony.dto.response.ApiError;

import org.springframework.http.HttpStatus;

import java.util.Map;

public final class TrustFailure extends RuntimeException {
    public final HttpStatus status;
    public final ApiError error;

    public TrustFailure(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.error = new ApiError(code, message, Map.of());
    }
}
