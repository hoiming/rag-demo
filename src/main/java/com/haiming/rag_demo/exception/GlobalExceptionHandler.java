package com.haiming.rag_demo.exception;

import com.haiming.rag_demo.api.ErrorResponse;
import com.haiming.rag_demo.service.LlmResilienceService;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.Instant;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private final boolean includeInternalErrorMessage;

    public GlobalExceptionHandler(@Value("${app.error.include-internal-message:false}") boolean includeInternalErrorMessage) {
        this.includeInternalErrorMessage = includeInternalErrorMessage;
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> handleNotFound(IllegalArgumentException ex, HttpServletRequest request) {
        log.warn("not found path={} message={}", request.getRequestURI(), ex.getMessage());
        return build(HttpStatus.NOT_FOUND, "not_found", ex.getMessage(), request);
    }

    @ExceptionHandler({
            MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class
    })
    public ResponseEntity<ErrorResponse> handleBadRequest(Exception ex, HttpServletRequest request) {
        log.warn("bad request path={} message={}", request.getRequestURI(), ex.getMessage());
        return build(HttpStatus.BAD_REQUEST, "bad_request", ex.getMessage(), request);
    }

    @ExceptionHandler(LlmResilienceService.LlmTemporarilyUnavailableException.class)
    public ResponseEntity<ErrorResponse> handleLlmUnavailable(
            LlmResilienceService.LlmTemporarilyUnavailableException ex,
            HttpServletRequest request
    ) {
        log.warn("llm unavailable path={} message={}", request.getRequestURI(), ex.getMessage());
        return build(HttpStatus.SERVICE_UNAVAILABLE, "llm_unavailable", ex.getMessage(), request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception ex, HttpServletRequest request) {
        log.error("unexpected server error path={}", request.getRequestURI(), ex);
        String message = includeInternalErrorMessage && ex.getMessage() != null
                ? ex.getMessage()
                : "Unexpected server error";
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "internal_error", message, request);
    }

    private ResponseEntity<ErrorResponse> build(
            HttpStatus status,
            String code,
            String message,
            HttpServletRequest request
    ) {
        ErrorResponse body = new ErrorResponse(
                code,
                message == null ? status.getReasonPhrase() : message,
                Instant.now().toString(),
                request.getRequestURI()
        );
        return ResponseEntity.status(status).body(body);
    }
}
