package com.rabi.matrimony.dto.response;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatusCode;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record ApiError(Instant timestamp, int status, String code, String message,
                       String path, Map<String, List<String>> fieldErrors) {

    public ApiError(String code, String message, Map<String, List<String>> fieldErrors) {
        this(Instant.now(), 0, code, message, "", fieldErrors);
    }

    public ApiError withRequest(HttpStatusCode status, HttpServletRequest request) {
        return at(status.value(), request.getRequestURI());
    }

    public ApiError at(int status, String path) {
        return new ApiError(timestamp, status, code, message, path, fieldErrors);
    }
}
