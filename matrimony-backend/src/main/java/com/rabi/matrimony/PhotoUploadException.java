package com.rabi.matrimony;

import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Map;

final class PhotoUploadException extends RuntimeException {

    private final HttpStatus status;
    private final ApiError error;

    PhotoUploadException(HttpStatus status, String code, String message, boolean fieldError) {
        super(message);
        this.status = status;
        error = new ApiError(code, message, fieldError ? Map.of("file", List.of(message)) : Map.of());
    }

    static PhotoUploadException tooLarge() {
        return new PhotoUploadException(HttpStatus.PAYLOAD_TOO_LARGE, "PHOTO_TOO_LARGE",
                "Use an image no larger than 5 MiB.", true);
    }

    static PhotoUploadException storageUnavailable() {
        return new PhotoUploadException(HttpStatus.SERVICE_UNAVAILABLE, "PHOTO_STORAGE_UNAVAILABLE",
                "Photo storage is temporarily unavailable. Please try again.", false);
    }

    HttpStatus status() {
        return status;
    }

    ApiError error() {
        return error;
    }
}
