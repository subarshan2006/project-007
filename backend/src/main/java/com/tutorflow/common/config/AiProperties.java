package com.tutorflow.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Optional Gemini Vision / translation settings for handwritten session-sheet extraction
 * and Tamil parent-message translation.
 */
@ConfigurationProperties(prefix = "tutorflow.ai")
public record AiProperties(
        String geminiApiKey,
        String geminiModel,
        String geminiApiBaseUrl
) {
    public boolean isGeminiConfigured() {
        return geminiApiKey != null && !geminiApiKey.isBlank();
    }

    public String resolvedModel() {
        return geminiModel != null && !geminiModel.isBlank() ? geminiModel.trim() : "gemini-2.5-flash";
    }

    public String resolvedBaseUrl() {
        return geminiApiBaseUrl != null && !geminiApiBaseUrl.isBlank()
                ? geminiApiBaseUrl.trim()
                : "https://generativelanguage.googleapis.com/v1beta";
    }
}
