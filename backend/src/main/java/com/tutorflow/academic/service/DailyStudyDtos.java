package com.tutorflow.academic.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.tutorflow.academic.domain.DailyStudyActivity;
import com.tutorflow.academic.domain.DailyStudyInputMethod;
import com.tutorflow.academic.domain.DailyStudyVerificationStatus;

/**
 * Structured DTOs for Unified Daily Study parsing, verification, drafts, voice transcription, and parent preview.
 */
public final class DailyStudyDtos {

    private DailyStudyDtos() {
    }

    public enum StudentMatchStatus {
        MATCHED,
        AMBIGUOUS,
        UNMATCHED
    }

    public record CandidateMatchDto(
            UUID studentId,
            String fullName,
            String admissionNumber,
            String preferredLanguage
    ) {
    }

    public record ParsedStudentRecordDto(
            String extractedStudentName,
            UUID matchedStudentId,
            String matchedStudentName,
            String preferredLanguage,
            StudentMatchStatus matchStatus,
            BigDecimal confidence,
            List<CandidateMatchDto> ambiguousCandidates,
            List<DailyStudyActivity> activities,
            String remarks,
            String homework,
            String summaryTopics,
            String summaryCovered,
            boolean needsReview,
            List<String> warnings
    ) {
    }

    public record ParseMessageResponseDto(
            String extractionMode,
            LocalDate date,
            String warning,
            List<ParsedStudentRecordDto> records
    ) {
    }

    public record AudioTranscriptionResponseDto(
            String mode,
            String transcript,
            String detectedLanguage,
            String warning
    ) {
    }

    public record ParentPreviewEntryCommand(
            UUID studentId,
            String studentName,
            String preferredLanguage,
            List<DailyStudyActivity> activities,
            String topics,
            String sessionCovered,
            String homework,
            String remarks
    ) {
    }

    public record ParentMessagePreviewDto(
            UUID studentId,
            String studentName,
            String preferredLanguage,
            String messageText
    ) {
    }

    public record DailyStudyEntryResponseFields(
            List<DailyStudyActivity> activities,
            DailyStudyVerificationStatus verificationStatus,
            DailyStudyInputMethod inputMethod,
            String remarks
    ) {
    }
}
