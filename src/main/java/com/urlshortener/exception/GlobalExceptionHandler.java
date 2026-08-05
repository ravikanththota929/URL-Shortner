package com.urlshortener.exception;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.net.URI;
import java.time.Instant;
import java.util.stream.Collectors;

/**
 * Global exception handler using RFC 7807 {@link ProblemDetail} responses.
 * Every response carries, in addition to the standard {@code type}/
 * {@code title}/{@code status}/{@code detail}/{@code instance} fields, a
 * stable {@code errorCode} extension property (safe for clients to branch
 * on programmatically, independent of the human-readable {@code detail}
 * text) and a {@code timestamp}. No stack traces, SQL, Redis/PostgreSQL
 * host details, internal class names, or credentials are ever returned to
 * the client — unexpected exceptions are logged server-side with full
 * detail and reported to the client only generically.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ShortUrlNotFoundException.class)
    public ProblemDetail handleNotFound(ShortUrlNotFoundException ex, HttpServletRequest request) {
        return problemDetail(HttpStatus.NOT_FOUND, ex.getMessage(), "SHORT_URL_NOT_FOUND", request);
    }

    @ExceptionHandler(InvalidAnalyticsRangeException.class)
    public ProblemDetail handleInvalidAnalyticsRange(InvalidAnalyticsRangeException ex, HttpServletRequest request) {
        return problemDetail(HttpStatus.BAD_REQUEST, ex.getMessage(), "INVALID_ANALYTICS_RANGE", request);
    }

    @ExceptionHandler(ShortUrlExpiredException.class)
    public ProblemDetail handleExpired(ShortUrlExpiredException ex, HttpServletRequest request) {
        return problemDetail(HttpStatus.GONE, ex.getMessage(), "SHORT_URL_EXPIRED", request);
    }

    @ExceptionHandler(ShortCodeAlreadyExistsException.class)
    public ProblemDetail handleConflict(ShortCodeAlreadyExistsException ex, HttpServletRequest request) {
        return problemDetail(HttpStatus.CONFLICT, ex.getMessage(), "SHORT_CODE_ALREADY_EXISTS", request);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidation(MethodArgumentNotValidException ex, HttpServletRequest request) {
        String detail = ex.getBindingResult().getFieldErrors().stream()
                .map(fieldError -> fieldError.getField() + ": " + fieldError.getDefaultMessage())
                .collect(Collectors.joining("; "));
        ProblemDetail problemDetail = problemDetail(HttpStatus.BAD_REQUEST,
                detail.isBlank() ? "Validation failed" : detail, "VALIDATION_FAILED", request);
        problemDetail.setTitle("Validation Failed");
        return problemDetail;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail handleUnreadableBody(HttpMessageNotReadableException ex, HttpServletRequest request) {
        return problemDetail(HttpStatus.BAD_REQUEST, "Malformed or missing request body",
                "MALFORMED_REQUEST_BODY", request);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail handleTypeMismatch(MethodArgumentTypeMismatchException ex, HttpServletRequest request) {
        // e.g. an unparsable `from`/`to` query parameter on the analytics
        // endpoint — a client input error, not a server error, so this must
        // map to 400 rather than falling through to the generic 500 handler.
        String detail = "Invalid value for parameter '" + ex.getName() + "'";
        return problemDetail(HttpStatus.BAD_REQUEST, detail, "INVALID_REQUEST_PARAMETER", request);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ProblemDetail handleUnsupportedMediaType(HttpMediaTypeNotSupportedException ex, HttpServletRequest request) {
        return problemDetail(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported content type",
                "UNSUPPORTED_MEDIA_TYPE", request);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleIllegalArgument(IllegalArgumentException ex, HttpServletRequest request) {
        return problemDetail(HttpStatus.BAD_REQUEST, ex.getMessage(), "INVALID_ARGUMENT", request);
    }

    @ExceptionHandler(RateLimitExceededException.class)
    public ResponseEntity<ProblemDetail> handleRateLimitExceeded(RateLimitExceededException ex, HttpServletRequest request) {
        ProblemDetail problemDetail = problemDetail(
                HttpStatus.TOO_MANY_REQUESTS, ex.getMessage(), "RATE_LIMIT_EXCEEDED", request);
        problemDetail.setTitle("Rate Limit Exceeded");
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getRetryAfterSeconds()))
                .body(problemDetail);
    }

    @ExceptionHandler(ShortCodeGenerationException.class)
    public ProblemDetail handleGenerationFailure(ShortCodeGenerationException ex, HttpServletRequest request) {
        log.error("Short code generation exhausted retries", ex);
        return problemDetail(HttpStatus.INTERNAL_SERVER_ERROR,
                "Unable to generate a unique short code. Please try again.", "SHORT_CODE_GENERATION_FAILED", request);
    }

    @ExceptionHandler(DataAccessException.class)
    public ProblemDetail handleDependencyFailure(DataAccessException ex, HttpServletRequest request) {
        // A genuine, unexpected dependency failure (e.g. the database is
        // unreachable) — logged with full detail server-side for debugging,
        // but the client only ever sees a generic message; no PostgreSQL/Redis
        // implementation details are exposed.
        log.error("Database dependency failure", ex);
        return problemDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "A required service is temporarily unavailable. Please try again.", "DEPENDENCY_UNAVAILABLE", request);
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception ex, HttpServletRequest request) {
        log.error("Unhandled exception", ex);
        return problemDetail(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred.", "INTERNAL_ERROR", request);
    }

    /**
     * Builds a {@link ProblemDetail} with the fields common to every error
     * response in this API: {@code instance} (the request path) and the two
     * extension properties {@code errorCode} (stable, machine-readable) and
     * {@code timestamp}.
     */
    private ProblemDetail problemDetail(HttpStatus status, String detail, String errorCode, HttpServletRequest request) {
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(status, detail);
        problemDetail.setInstance(URI.create(request.getRequestURI()));
        problemDetail.setProperty("errorCode", errorCode);
        problemDetail.setProperty("timestamp", Instant.now());
        return problemDetail;
    }
}
