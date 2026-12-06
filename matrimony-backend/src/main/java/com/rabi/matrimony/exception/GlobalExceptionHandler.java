package com.rabi.matrimony.exception;

import com.rabi.matrimony.dto.response.ApiError;
import com.rabi.matrimony.service.ProfileService;

import org.slf4j.LoggerFactory;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.web.ErrorResponse;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mail.MailException;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler implements ResponseBodyAdvice<Object> {

    @Override
    public boolean supports(MethodParameter type, Class<? extends HttpMessageConverter<?>> converter) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter type, MediaType media,
                                  Class<? extends HttpMessageConverter<?>> converter,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        if (body instanceof ApiError error && response instanceof ServletServerHttpResponse servlet) {
            return error.at(servlet.getServletResponse().getStatus(), request.getURI().getPath());
        }
        return body;
    }

    @ExceptionHandler(ApiFailure.class)
    public ResponseEntity<ApiError> handleApiFailure(ApiFailure failure) {
        return ResponseEntity.status(failure.status()).body(failure.error());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiError handleValidation(MethodArgumentNotValidException exception) {
        Map<String, List<String>> fieldErrors = new LinkedHashMap<>();
        for (var error : exception.getBindingResult().getFieldErrors()) {
            fieldErrors.computeIfAbsent(error.getField(), field -> new ArrayList<>())
                    .add(error.getDefaultMessage());
        }
        return new ApiError("VALIDATION_FAILED", "Check the submitted fields.", fieldErrors);
    }

    @ExceptionHandler(RateLimitExceeded.class)
    public ResponseEntity<ApiError> handleRateLimit(RateLimitExceeded exception) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, Long.toString(exception.retryAfter()))
                .body(new ApiError("RATE_LIMITED", "Too many requests. Wait and try again.", Map.of()));
    }

    @ExceptionHandler(TrustFailure.class)
    public ResponseEntity<ApiError> handleTrustFailure(TrustFailure failure) {
        return ResponseEntity.status(failure.status).body(failure.error);
    }

    @ExceptionHandler(PhotoUploadException.class)
    public ResponseEntity<ApiError> handlePhotoFailure(PhotoUploadException failure) {
        return ResponseEntity.status(failure.status()).body(failure.error());
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiError> handleUploadSize() {
        return handlePhotoFailure(PhotoUploadException.tooLarge());
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiError handleMissingPart(MissingServletRequestPartException failure) {
        return new ApiError("MISSING_REQUEST_PART", "Check the submitted fields.",
                Map.of(failure.getRequestPartName(), List.of("This part is required.")));
    }

    @ExceptionHandler(ProfileService.ProfileFailure.class)
    public ResponseEntity<ApiError> handleProfileFailure(ProfileService.ProfileFailure failure) {
        return ResponseEntity.status(failure.status).body(failure.error);
    }

    @ExceptionHandler(MailException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public ApiError handleMailFailure() {
        return new ApiError("MAIL_UNAVAILABLE", "Email delivery is temporarily unavailable.", Map.of());
    }

    @ExceptionHandler({DataAccessResourceFailureException.class, CannotCreateTransactionException.class})
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public ApiError handleDatabaseUnavailable() {
        return new ApiError("DATABASE_UNAVAILABLE",
                "The app could not connect to PostgreSQL. Check that the database is running, then try again.", Map.of());
    }

    @ExceptionHandler(JpaSystemException.class)
    public ResponseEntity<ApiError> handleJpaConnectionFailure(JpaSystemException failure) {
        if (failure.getMostSpecificCause() instanceof SQLException sql) {
            String state = sql.getSQLState();
            if ((state != null && (state.startsWith("08") || state.equals("57P01")))
                    || "Connection is closed".equals(sql.getMessage())) {
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(handleDatabaseUnavailable());
            }
        }
        return handleUnexpected(failure);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiError handleUnreadableBody() {
        return new ApiError("INVALID_REQUEST_BODY", "Send a valid JSON request body.", Map.of());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(Exception failure) {
        if (failure instanceof ErrorResponse response) {
            var status = response.getStatusCode();
            String message = status.is5xxServerError() ? "The request could not be completed." : response.getBody().getDetail();
            return ResponseEntity.status(status).headers(response.getHeaders())
                    .body(new ApiError("HTTP_" + status.value(), message, Map.of()));
        }
        LoggerFactory.getLogger(GlobalExceptionHandler.class).error("Unexpected API error", failure);
        return ResponseEntity.internalServerError().body(new ApiError("INTERNAL_ERROR",
                "The request could not be completed.", Map.of()));
    }

}
