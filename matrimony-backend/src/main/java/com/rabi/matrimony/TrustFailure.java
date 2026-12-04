package com.rabi.matrimony;

import org.springframework.http.HttpStatus;

import java.util.Map;

final class TrustFailure extends RuntimeException {
    final HttpStatus status;
    final ApiError error;

    TrustFailure(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.error = new ApiError(code, message, Map.of());
    }
}
