package com.tutorflow.common.error;

import java.util.List;

/**
 * Base runtime exception mapped to a consistent RFC 7807 ProblemDetail response.
 */
public class ApiException extends RuntimeException {

    private final ErrorCode errorCode;
    private final Long retryAfterSeconds;
    private final List<GlobalExceptionHandler.FieldViolation> fieldErrors;

    public ApiException(ErrorCode errorCode, String message) {
        this(errorCode, message, null, null);
    }

    public ApiException(
            ErrorCode errorCode,
            String message,
            Long retryAfterSeconds,
            List<GlobalExceptionHandler.FieldViolation> fieldErrors
    ) {
        super(message);
        this.errorCode = errorCode;
        this.retryAfterSeconds = retryAfterSeconds;
        this.fieldErrors = fieldErrors;
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

    public Long retryAfterSeconds() {
        return retryAfterSeconds;
    }

    public List<GlobalExceptionHandler.FieldViolation> fieldErrors() {
        return fieldErrors;
    }
}
