package com.tutorflow.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Controls automatic keyless English-to-Tamil translation and local Tesseract OCR extraction.
 */
@ConfigurationProperties(prefix = "tutorflow.translation")
public record TranslationProperties(
        boolean enabled,
        int timeoutMs,
        String tesseractPath,
        boolean ocrEnabled
) {
    public int resolvedTimeoutMs() {
        return timeoutMs > 0 ? timeoutMs : 3000;
    }

    public String resolvedTesseractPath() {
        return tesseractPath != null && !tesseractPath.isBlank()
                ? tesseractPath.trim()
                : "/opt/homebrew/bin/tesseract";
    }
}
