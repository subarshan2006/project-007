package com.tutorflow.academic.web;

import java.time.LocalDate;
import java.util.UUID;

import com.tutorflow.academic.domain.EducationBoard;
import com.tutorflow.academic.domain.SyllabusStatus;
import com.tutorflow.academic.service.SyllabusService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/syllabus")
@Tag(name = "Syllabus", description = "Board-aware syllabus chapters, completion progress, and revision tracking")
public class SyllabusController {

    private final SyllabusService syllabusService;

    public SyllabusController(SyllabusService syllabusService) {
        this.syllabusService = syllabusService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ATTENDANCE_MARK') or hasAuthority('BATCH_VIEW_ASSIGNED') or hasAuthority('BATCH_VIEW_ALL')")
    @Operation(summary = "List syllabus chapters and completion percentage")
    public ResponseEntity<SyllabusService.SyllabusOverviewDto> listSyllabus(
            @RequestParam(required = false) UUID batchId,
            @RequestParam(required = false) EducationBoard board
    ) {
        return ResponseEntity.ok(syllabusService.listSyllabus(batchId, board));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ATTENDANCE_MARK')")
    @Operation(summary = "Add a chapter or topic to syllabus tracker")
    public ResponseEntity<SyllabusService.SyllabusEntryDto> createChapter(
            @Valid @RequestBody CreateChapterRequest req
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(syllabusService.createChapter(
                new SyllabusService.CreateSyllabusCommand(
                        req.batchId(),
                        req.educationBoard(),
                        req.subject(),
                        req.chapterName(),
                        req.topics(),
                        req.completionPct(),
                        req.status(),
                        req.notes()
                )
        ));
    }

    @PatchMapping("/{entryId}")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ATTENDANCE_MARK')")
    @Operation(summary = "Update chapter completion percentage, status, or log a revision session")
    public ResponseEntity<SyllabusService.SyllabusEntryDto> updateChapter(
            @PathVariable UUID entryId,
            @Valid @RequestBody UpdateChapterRequest req
    ) {
        return ResponseEntity.ok(syllabusService.updateChapter(
                entryId,
                new SyllabusService.UpdateSyllabusCommand(
                        req.educationBoard(),
                        req.chapterName(),
                        req.topics(),
                        req.completionPct(),
                        req.status(),
                        req.completedDate(),
                        req.logRevision(),
                        req.notes()
                )
        ));
    }

    @DeleteMapping("/{entryId}")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('CENTRE_MANAGE')")
    @Operation(summary = "Delete a syllabus chapter entry")
    public ResponseEntity<Void> deleteChapter(@PathVariable UUID entryId) {
        syllabusService.deleteChapter(entryId);
        return ResponseEntity.noContent().build();
    }

    public record CreateChapterRequest(
            @NotNull UUID batchId,
            EducationBoard educationBoard,
            @NotBlank @Size(max = 120) String subject,
            @NotBlank @Size(max = 200) String chapterName,
            @Size(max = 2000) String topics,
            @Min(0) @Max(100) Integer completionPct,
            SyllabusStatus status,
            @Size(max = 1000) String notes
    ) {
    }

    public record UpdateChapterRequest(
            EducationBoard educationBoard,
            @Size(max = 200) String chapterName,
            @Size(max = 2000) String topics,
            @Min(0) @Max(100) Integer completionPct,
            SyllabusStatus status,
            LocalDate completedDate,
            Boolean logRevision,
            @Size(max = 1000) String notes
    ) {
    }
}
