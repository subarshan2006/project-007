package com.tutorflow.student.domain;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.error.GlobalExceptionHandler;
import org.springframework.util.StringUtils;

/**
 * Validates and normalizes guardian phone numbers (8 to 15 digits with optional leading '+').
 */
public final class PhoneValidator {

    private static final Pattern PHONE_PATTERN = Pattern.compile("^\\+?[1-9]\\d{7,14}$");

    private PhoneValidator() {
    }

    public static String normalizeRequired(String rawPhone, String fieldName) {
        if (!StringUtils.hasText(rawPhone)) {
            throw validationError(fieldName, "Phone number is required.");
        }
        return validateAndNormalize(rawPhone, fieldName);
    }

    public static String normalizeOptional(String rawPhone, String fieldName) {
        if (!StringUtils.hasText(rawPhone)) {
            return null;
        }
        return validateAndNormalize(rawPhone, fieldName);
    }

    public static Optional<String> tryNormalize(String rawPhone) {
        if (!StringUtils.hasText(rawPhone)) {
            return Optional.empty();
        }
        String stripped = rawPhone.trim().replaceAll("[\\s\\-().]", "");
        return PHONE_PATTERN.matcher(stripped).matches() ? Optional.of(stripped) : Optional.empty();
    }

    private static String validateAndNormalize(String rawPhone, String fieldName) {
        String stripped = rawPhone.trim().replaceAll("[\\s\\-().]", "");
        if (!PHONE_PATTERN.matcher(stripped).matches()) {
            throw validationError(
                    fieldName,
                    "Phone number must contain 8-15 digits with optional leading '+' (e.g. +919876543210)."
            );
        }
        return stripped;
    }

    private static ApiException validationError(String field, String message) {
        return new ApiException(
                ErrorCode.VALIDATION_ERROR,
                "One or more request fields failed validation.",
                null,
                List.of(new GlobalExceptionHandler.FieldViolation(field, message))
        );
    }
}
