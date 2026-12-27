package com.tutorflow.academic.web;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.tutorflow.academic.domain.DailyStudyActivity;
import com.tutorflow.academic.domain.DailyStudyInputMethod;
import com.tutorflow.academic.domain.DailyStudyVerificationStatus;
import com.tutorflow.academic.domain.SessionUpdateMode;
import com.tutorflow.academic.service.DailyStudyDtos;
import com.tutorflow.academic.service.SessionImageExtractorService;
import com.tutorflow.academic.service.SessionUpdateService;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Endpoints for end-of-session parent updates (batch-wise, per-student, and handwritten sheet image OCR).
 */
@RestController
@RequestMapping("/api/v1/session-updates")
@Tag(name = "Session Updates", description = "End-of-session parent updates in parent's preferred language and handwritten sheet extraction")
public class SessionUpdateController {

    private final SessionUpdateService sessionUpdateService;

    public SessionUpdateController(SessionUpdateService sessionUpdateService) {
        this.sessionUpdateService = sessionUpdateService;
    }

    @GetMapping("/context")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ATTENDANCE_MARK') or hasAuthority('BATCH_VIEW_ASSIGNED') or hasAuthority('BATCH_VIEW_ALL')")
    @Operation(summary = "Load today's sessions and batch student roster with parent preferred language and attendance")
    public ResponseEntity<SessionUpdateService.SessionUpdateContextDto> getContext(
            @RequestParam(required = false) UUID batchId,
            @RequestParam(required = false) UUID classSessionId,
            @RequestParam(required = false) LocalDate date
    ) {
        return ResponseEntity.ok(sessionUpdateService.getContext(batchId, classSessionId, date));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ATTENDANCE_MARK') or hasAuthority('BATCH_VIEW_ASSIGNED') or hasAuthority('BATCH_VIEW_ALL')")
    @Operation(summary = "List recent dispatched end-of-session updates")
    public ResponseEntity<List<SessionUpdateService.SessionUpdateDto>> listRecentUpdates() {
        return ResponseEntity.ok(sessionUpdateService.listRecentUpdates());
    }

    @PostMapping("/batch")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ATTENDANCE_MARK')")
    @Operation(summary = "Send a batch-wise end-of-session update to selected students' parents in their preferred language")
    public ResponseEntity<SessionUpdateService.SessionUpdateDto> sendBatchUpdate(
            @Valid @RequestBody BatchUpdateRequest req
    ) {
        SessionUpdateService.SessionUpdateDto created = sessionUpdateService.createAndDispatchBatchUpdate(
                new SessionUpdateService.BatchUpdateCommand(
                        req.batchId(),
                        req.classSessionId(),
                        req.updateDate(),
                        req.topics(),
                        req.sessionCovered(),
                        req.homework(),
                        req.tamilTopics(),
                        req.tamilSessionCovered(),
                        req.studentIds()
                )
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PostMapping("/students")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ATTENDANCE_MARK')")
    @Operation(summary = "Send per-student or reviewed image-sheet session updates to each parent in their preferred language")
    public ResponseEntity<SessionUpdateService.SessionUpdateDto> sendStudentUpdates(
            @Valid @RequestBody StudentUpdatesRequest req
    ) {
        List<SessionUpdateService.StudentEntryCommand> entries = req.entries().stream()
                .map(e -> new SessionUpdateService.StudentEntryCommand(
                        e.studentId(),
                        e.extractedStudentName(),
                        e.topics(),
                        e.sessionCovered(),
                        e.homework(),
                        e.tamilTopics(),
                        e.tamilSessionCovered(),
                        e.confidenceScore(),
                        e.activities(),
                        e.verificationStatus(),
                        e.inputMethod(),
                        e.remarks()
                ))
                .toList();

        SessionUpdateService.SessionUpdateDto created = sessionUpdateService.createAndDispatchStudentUpdates(
                new SessionUpdateService.StudentUpdatesCommand(
                        req.batchId(),
                        req.classSessionId(),
                        req.updateDate(),
                        req.mode(),
                        entries,
                        Boolean.TRUE.equals(req.saveAsDraft())
                )
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PostMapping("/{updateId}/dispatch-draft")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ATTENDANCE_MARK')")
    @Operation(summary = "Confirm a saved Daily Study draft and send parent WhatsApp updates")
    public ResponseEntity<SessionUpdateService.SessionUpdateDto> dispatchDraft(
            @PathVariable UUID updateId
    ) {
        return ResponseEntity.ok(sessionUpdateService.dispatchDraftUpdate(updateId));
    }

    @PostMapping("/parse-message")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ATTENDANCE_MARK')")
    @Operation(summary = "Parse a natural-language multi-student daily study message (English, Tamil, or Tanglish)")
    public ResponseEntity<DailyStudyDtos.ParseMessageResponseDto> parseDailyStudyMessage(
            @Valid @RequestBody ParseMessageRequest req
    ) {
        return ResponseEntity.ok(sessionUpdateService.parseDailyStudyMessage(
                req.messageText(),
                req.batchId(),
                req.updateDate(),
                req.defaultSubject()
        ));
    }

    @PostMapping(value = "/transcribe-audio", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ATTENDANCE_MARK')")
    @Operation(summary = "Transcribe tutor voice note audio into text for Daily Study review")
    public ResponseEntity<DailyStudyDtos.AudioTranscriptionResponseDto> transcribeAudio(
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false) String languageHint
    ) {
        if (file == null || file.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Please attach a recorded audio file.");
        }
        try {
            return ResponseEntity.ok(sessionUpdateService.transcribeDailyStudyAudio(
                    file.getBytes(),
                    file.getContentType(),
                    languageHint
            ));
        } catch (IOException ex) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Could not read uploaded audio recording.");
        }
    }

    @PostMapping("/preview-parent-messages")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ATTENDANCE_MARK')")
    @Operation(summary = "Preview exact localized individual parent WhatsApp messages prior to dispatch")
    public ResponseEntity<List<DailyStudyDtos.ParentMessagePreviewDto>> previewParentMessages(
            @Valid @RequestBody ParentMessagesPreviewRequest req
    ) {
        return ResponseEntity.ok(sessionUpdateService.previewParentMessages(
                req.updateDate(),
                req.entries()
        ));
    }

    @PostMapping("/preview-tamil")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ATTENDANCE_MARK')")
    @Operation(summary = "Preview automatic English-to-Tamil translation for topics, session covered, and homework")
    public ResponseEntity<SessionUpdateService.TamilPreviewDto> previewTamil(
            @RequestBody TamilPreviewRequest req
    ) {
        return ResponseEntity.ok(sessionUpdateService.previewTamil(
                req.topics(), req.sessionCovered(), req.homework()
        ));
    }

    private static final long MAX_SCAN_FILE_BYTES = 15L * 1024 * 1024;
    private static final Set<String> ALLOWED_SCAN_MIMES = Set.of(
            "image/jpeg", "image/jpg", "image/png", "image/webp", "application/pdf"
    );

    @PostMapping(value = "/extract-image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ATTENDANCE_MARK')")
    @Operation(summary = "Upload single or multiple handwritten study sheet images or PDFs for OCR extraction")
    public ResponseEntity<SessionImageExtractorService.ExtractionResult> extractFromImage(
            @RequestParam(value = "file", required = false) MultipartFile file,
            @RequestParam(value = "files", required = false) List<MultipartFile> files,
            @RequestParam(required = false) UUID batchId
    ) {
        List<MultipartFile> allUploads = new ArrayList<>();
        if (files != null) {
            for (MultipartFile f : files) {
                if (f != null && !f.isEmpty()) allUploads.add(f);
            }
        }
        if (file != null && !file.isEmpty() && allUploads.isEmpty()) {
            allUploads.add(file);
        }
        if (allUploads.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Please attach at least one image (JPG, PNG, WEBP) or PDF file.");
        }

        List<SessionImageExtractorService.UploadedPage> pages = new ArrayList<>(allUploads.size());
        int pageNum = 1;
        for (MultipartFile upload : allUploads) {
            if (upload.getSize() > MAX_SCAN_FILE_BYTES) {
                throw new ApiException(ErrorCode.VALIDATION_ERROR, "Uploaded sheet file exceeds the 15 MB limit.");
            }
            String contentType = upload.getContentType();
            String normType = contentType != null ? contentType.toLowerCase() : "";
            if (!normType.isEmpty() && !ALLOWED_SCAN_MIMES.contains(normType) && !normType.startsWith("image/")) {
                throw new ApiException(ErrorCode.VALIDATION_ERROR, "Only JPEG, PNG, WEBP images and PDF files are supported.");
            }
            try {
                pages.add(new SessionImageExtractorService.UploadedPage(
                        upload.getBytes(),
                        normType.isEmpty() ? "image/jpeg" : normType,
                        upload.getOriginalFilename(),
                        pageNum++
                ));
            } catch (IOException ex) {
                throw new ApiException(ErrorCode.VALIDATION_ERROR, "Could not read uploaded sheet file.");
            }
        }

        return ResponseEntity.ok(sessionUpdateService.extractFromUploadedPages(pages, batchId));
    }

    @GetMapping(value = "/register-template", produces = MediaType.APPLICATION_PDF_VALUE)
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ATTENDANCE_MARK') or hasAuthority('BATCH_VIEW_ASSIGNED') or hasAuthority('BATCH_VIEW_ALL')")
    @Operation(summary = "Download printable Daily Study Register Sheet PDF template with fixed OCR-friendly columns")
    public ResponseEntity<byte[]> downloadRegisterTemplate(
            @RequestParam(required = false) UUID batchId,
            @RequestParam(required = false) LocalDate date
    ) {
        byte[] pdf = sessionUpdateService.exportRegisterTemplatePdf(batchId, date);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"daily-study-register.pdf\"")
                .contentType(MediaType.APPLICATION_PDF)
                .body(pdf);
    }

    public record BatchUpdateRequest(
            @NotNull UUID batchId,
            UUID classSessionId,
            LocalDate updateDate,
            @NotBlank @Size(max = 500) String topics,
            @NotBlank @Size(max = 2000) String sessionCovered,
            @Size(max = 1000) String homework,
            @Size(max = 500) String tamilTopics,
            @Size(max = 2000) String tamilSessionCovered,
            List<UUID> studentIds
    ) {
    }

    public record StudentEntryRequest(
            @NotNull UUID studentId,
            @Size(max = 160) String extractedStudentName,
            @Size(max = 500) String topics,
            @Size(max = 2000) String sessionCovered,
            @Size(max = 1000) String homework,
            @Size(max = 500) String tamilTopics,
            @Size(max = 2000) String tamilSessionCovered,
            BigDecimal confidenceScore,
            List<DailyStudyActivity> activities,
            DailyStudyVerificationStatus verificationStatus,
            DailyStudyInputMethod inputMethod,
            @Size(max = 1000) String remarks
    ) {
    }

    public record StudentUpdatesRequest(
            UUID batchId,
            UUID classSessionId,
            LocalDate updateDate,
            SessionUpdateMode mode,
            Boolean saveAsDraft,
            @NotEmpty @Valid List<StudentEntryRequest> entries
    ) {
    }

    public record ParseMessageRequest(
            @NotBlank @Size(max = 6000) String messageText,
            UUID batchId,
            LocalDate updateDate,
            @Size(max = 120) String defaultSubject
    ) {
    }

    public record ParentMessagesPreviewRequest(
            LocalDate updateDate,
            @NotEmpty List<DailyStudyDtos.ParentPreviewEntryCommand> entries
    ) {
    }

    public record TamilPreviewRequest(
            @Size(max = 500) String topics,
            @Size(max = 2000) String sessionCovered,
            @Size(max = 1000) String homework
    ) {
    }
}
