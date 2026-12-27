package com.tutorflow.academic.web;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.tutorflow.academic.domain.HomeworkStatus;
import com.tutorflow.academic.service.HomeworkService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/homework")
@Tag(name = "Homework", description = "Assign batch or individual homework, track completion, and notify parents")
public class HomeworkController {

    private final HomeworkService homeworkService;

    public HomeworkController(HomeworkService homeworkService) {
        this.homeworkService = homeworkService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ATTENDANCE_MARK') or hasAuthority('BATCH_VIEW_ASSIGNED') or hasAuthority('BATCH_VIEW_ALL')")
    @Operation(summary = "List homework assignments with submission tracking")
    public ResponseEntity<List<HomeworkService.HomeworkAssignmentDto>> listHomework(
            @RequestParam(required = false) UUID batchId,
            @RequestParam(required = false) HomeworkStatus status
    ) {
        return ResponseEntity.ok(homeworkService.listHomework(batchId, status));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ATTENDANCE_MARK')")
    @Operation(summary = "Create batch or individual student homework")
    public ResponseEntity<HomeworkService.HomeworkAssignmentDto> createHomework(
            @Valid @RequestBody CreateHomeworkRequest req
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(homeworkService.createHomework(
                new HomeworkService.CreateHomeworkCommand(
                        req.batchId(),
                        req.studentId(),
                        req.subject(),
                        req.title(),
                        req.description(),
                        req.dueDate(),
                        Boolean.TRUE.equals(req.notifyParents())
                )
        ));
    }

    @PatchMapping("/submissions/{submissionId}")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ATTENDANCE_MARK')")
    @Operation(summary = "Update a student's homework completion status and tutor remarks")
    public ResponseEntity<HomeworkService.SubmissionDto> updateSubmission(
            @PathVariable UUID submissionId,
            @Valid @RequestBody UpdateSubmissionRequest req
    ) {
        return ResponseEntity.ok(homeworkService.updateSubmissionStatus(
                new HomeworkService.UpdateSubmissionCommand(
                        submissionId,
                        req.status(),
                        req.tutorRemarks(),
                        Boolean.TRUE.equals(req.notifyParent())
                )
        ));
    }

    public record CreateHomeworkRequest(
            UUID batchId,
            UUID studentId,
            @NotBlank @Size(max = 120) String subject,
            @NotBlank @Size(max = 200) String title,
            @Size(max = 2000) String description,
            @NotNull LocalDate dueDate,
            Boolean notifyParents
    ) {
    }

    public record UpdateSubmissionRequest(
            @NotNull HomeworkStatus status,
            @Size(max = 1000) String tutorRemarks,
            Boolean notifyParent
    ) {
    }
}
