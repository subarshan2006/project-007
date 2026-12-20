package com.tutorflow.academic.web;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.tutorflow.academic.domain.SessionUpdateMode;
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
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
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
                        e.confidenceScore()
                ))
                .toList();

        SessionUpdateService.SessionUpdateDto created = sessionUpdateService.createAndDispatchStudentUpdates(
                new SessionUpdateService.StudentUpdatesCommand(
                        req.batchId(),
                        req.classSessionId(),
                        req.updateDate(),
                        req.mode(),
                        entries
                )
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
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

    @PostMapping(value = "/extract-image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ATTENDANCE_MARK')")
    @Operation(summary = "Upload a handwritten session sheet image to extract student names, topics, and session covered")
    public ResponseEntity<SessionImageExtractorService.ExtractionResult> extractFromImage(
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false) UUID batchId
    ) {
        if (file == null || file.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Please attach an image file to extract.");
        }
        String contentType = file.getContentType();
        if (contentType != null && !contentType.startsWith("image/")) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Only image files (JPG, PNG, WEBP) are supported.");
        }
        try {
            return ResponseEntity.ok(
                    sessionUpdateService.extractFromUploadedImage(file.getBytes(), contentType, batchId)
            );
        } catch (IOException ex) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Could not read uploaded image file.");
        }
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
            @NotBlank @Size(max = 500) String topics,
            @NotBlank @Size(max = 2000) String sessionCovered,
            @Size(max = 1000) String homework,
            @Size(max = 500) String tamilTopics,
            @Size(max = 2000) String tamilSessionCovered,
            BigDecimal confidenceScore
    ) {
    }

    public record StudentUpdatesRequest(
            UUID batchId,
            UUID classSessionId,
            LocalDate updateDate,
            SessionUpdateMode mode,
            @NotEmpty @Valid List<StudentEntryRequest> entries
    ) {
    }

    public record TamilPreviewRequest(
            @Size(max = 500) String topics,
            @Size(max = 2000) String sessionCovered,
            @Size(max = 1000) String homework
    ) {
    }
}
