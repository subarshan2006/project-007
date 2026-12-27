package com.tutorflow.academic.domain;

import java.io.Serializable;

/**
 * Structured daily study activity record shared across Message NLP, Scanner OCR, Voice, and Manual entries.
 */
public record DailyStudyActivity(
        String subject,
        String topic,
        Integer quantity,
        String unit,
        Integer correctAnswers,
        Integer assignedQuantity,
        String pendingWork,
        String homework
) implements Serializable {
}
