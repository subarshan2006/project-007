package com.tutorflow.common.error;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

import com.tutorflow.common.web.CorrelationIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Translates domain, validation, security, and unexpected exceptions into RFC 7807 ProblemDetail payloads.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ProblemDetail> handleApiException(ApiException ex, HttpServletRequest request) {
        ProblemDetail problem = buildProblem(
                ex.errorCode(),
                ex.getMessage(),
                request.getRequestURI(),
                ex.fieldErrors()
        );
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(ex.errorCode().httpStatus());
        if (ex.retryAfterSeconds() != null && ex.retryAfterSeconds() > 0) {
            problem.setProperty("retryAfterSeconds", ex.retryAfterSeconds());
            builder.header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.retryAfterSeconds()));
        }
        return builder.body(problem);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ProblemDetail handleConstraintViolation(
            ConstraintViolationException ex,
            HttpServletRequest request
    ) {
        List<FieldViolation> violations = ex.getConstraintViolations().stream()
                .map(v -> new FieldViolation(v.getPropertyPath().toString(), v.getMessage()))
                .toList();
        return buildProblem(
                ErrorCode.VALIDATION_ERROR,
                "One or more request parameters failed validation.",
                request.getRequestURI(),
                violations
        );
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ProblemDetail handleOptimisticLock(
            ObjectOptimisticLockingFailureException ex,
            HttpServletRequest request
    ) {
        return buildProblem(
                ErrorCode.CONFLICT,
                "Concurrent modification detected. Please refresh and try again.",
                request.getRequestURI(),
                null
        );
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ProblemDetail handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        return buildProblem(
                ErrorCode.FORBIDDEN,
                "You do not have permission to perform this action.",
                request.getRequestURI(),
                null
        );
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception ex, HttpServletRequest request) {
        log.error("Unhandled exception at path={}", request.getRequestURI(), ex);
        return buildProblem(
                ErrorCode.INTERNAL_ERROR,
                "An unexpected error occurred. Please try again later.",
                request.getRequestURI(),
                null
        );
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request
    ) {
        List<FieldViolation> violations = ex.getBindingResult().getFieldErrors().stream()
                .map(err -> new FieldViolation(err.getField(), err.getDefaultMessage()))
                .toList();
        ProblemDetail problem = buildProblem(
                ErrorCode.VALIDATION_ERROR,
                "One or more request fields failed validation.",
                request.getDescription(false).replace("uri=", ""),
                violations
        );
        return ResponseEntity.status(ErrorCode.VALIDATION_ERROR.httpStatus()).body(problem);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request
    ) {
        ProblemDetail problem = buildProblem(
                ErrorCode.MALFORMED_REQUEST,
                "Request body could not be parsed.",
                request.getDescription(false).replace("uri=", ""),
                null
        );
        return ResponseEntity.status(ErrorCode.MALFORMED_REQUEST.httpStatus()).body(problem);
    }

    public static ProblemDetail buildProblem(
            ErrorCode errorCode,
            String detail,
            String instancePath,
            List<FieldViolation> fieldErrors
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(errorCode.httpStatus(), detail);
        problem.setTitle(errorCode.title());
        problem.setType(URI.create("https://tutorflow.app/errors/"
                + errorCode.name().toLowerCase(Locale.ROOT).replace('_', '-')));
        if (instancePath != null) {
            problem.setInstance(URI.create(instancePath));
        }
        problem.setProperty("errorCode", errorCode.name());
        problem.setProperty("correlationId", MDC.get(CorrelationIdFilter.MDC_KEY));
        problem.setProperty("timestamp", Instant.now());
        if (fieldErrors != null && !fieldErrors.isEmpty()) {
            problem.setProperty("fieldErrors", fieldErrors);
        }
        return problem;
    }

    public record FieldViolation(String field, String message) {
    }
}
