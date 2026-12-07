package com.tutorflow.common.error;

/**
 * Base runtime exception mapped to a consistent RFC 7807 ProblemDetail response.
 */
public class ApiException extends RuntimeException {

    private final ErrorCode errorCode;

    public ApiException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public ErrorCode errorCode() {
        return errorCode;
    }
}
