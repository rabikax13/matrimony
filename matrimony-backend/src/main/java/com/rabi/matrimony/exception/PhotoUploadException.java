package com.rabi.matrimony.exception;

import com.rabi.matrimony.dto.response.ApiError;

import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Map;

public final class PhotoUploadException extends RuntimeException {

    private final HttpStatus status;
    private final ApiError error;

    public PhotoUploadException(HttpStatus status, String code, String message, boolean fieldError) {
        super(message);
        this.status = status;
        error = new ApiError(code, message, fieldError ? Map.of("file", List.of(message)) : Map.of());
    }

    public static PhotoUploadException tooLarge() {
        return new PhotoUploadException(HttpStatus.PAYLOAD_TOO_LARGE, "PHOTO_TOO_LARGE",
                "Use an image no larger than 5 MiB.", true);
    }

    public static PhotoUploadException storageUnavailable() {
        return new PhotoUploadException(HttpStatus.SERVICE_UNAVAILABLE, "PHOTO_STORAGE_UNAVAILABLE",
                "Photo storage is temporarily unavailable. Please try again.", false);
    }

    public HttpStatus status() {
        return status;
    }

    public ApiError error() {
        return error;
    }
}
