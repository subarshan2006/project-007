package com.tutorflow.batch.web;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.tutorflow.batch.domain.BatchStatus;
import com.tutorflow.batch.domain.EnrollmentStatus;
import com.tutorflow.batch.service.BatchDtos;
import com.tutorflow.batch.service.BatchService;
import com.tutorflow.common.web.PageResponse;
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

/**
 * Tenant-scoped API for managing class batches, tutor assignments, student enrollments, and transfers.
 */
@RestController
@RequestMapping("/api/v1/batches")
@Tag(name = "Batches", description = "Batch configuration, capacity, tutor assignment, enrollment, and effective-date transfers")
public class BatchController {

    private final BatchService batchService;

    public BatchController(BatchService batchService) {
        this.batchService = batchService;
    }

    @PostMapping
    @PreAuthorize("hasAuthority('BATCH_MANAGE')")
    @Operation(summary = "Create a new class batch")
    public ResponseEntity<BatchDtos.BatchDto> createBatch(@Valid @RequestBody CreateBatchRequest request) {
        BatchDtos.BatchDto created = batchService.createBatch(
                new BatchService.CreateBatchCommand(
                        request.name(),
                        request.code(),
                        request.subjects(),
                        request.grade(),
                        request.capacity(),
                        request.assignedTutorId(),
                        request.defaultRoom(),
                        request.notes()
                )
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping
    @PreAuthorize("hasAuthority('BATCH_VIEW_ALL') or hasAuthority('BATCH_VIEW_ASSIGNED')")
    @Operation(summary = "Search and filter batches in the authenticated centre")
    public ResponseEntity<PageResponse<BatchDtos.BatchDto>> listBatches(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) BatchStatus status,
            @RequestParam(required = false) String grade,
            @RequestParam(required = false) UUID tutorId,
            @RequestParam(required = false) String scope,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(batchService.listBatches(query, status, grade, tutorId, scope, page, size));
    }

    @GetMapping("/{batchId}")
    @PreAuthorize("hasAuthority('BATCH_VIEW_ALL') or hasAuthority('BATCH_VIEW_ASSIGNED')")
    @Operation(summary = "Get batch details")
    public ResponseEntity<BatchDtos.BatchDto> getBatch(@PathVariable UUID batchId) {
        return ResponseEntity.ok(batchService.getBatch(batchId));
    }

    @PatchMapping("/{batchId}")
    @PreAuthorize("hasAuthority('BATCH_MANAGE')")
    @Operation(summary = "Update batch fields, capacity, or assigned tutor")
    public ResponseEntity<BatchDtos.BatchDto> updateBatch(
            @PathVariable UUID batchId,
            @Valid @RequestBody UpdateBatchRequest request
    ) {
        return ResponseEntity.ok(batchService.updateBatch(
                batchId,
                new BatchService.UpdateBatchCommand(
                        request.name(),
                        request.code(),
                        request.subjects(),
                        request.grade(),
                        request.capacity(),
                        Boolean.TRUE.equals(request.clearCapacity()),
                        request.assignedTutorId(),
                        Boolean.TRUE.equals(request.clearAssignedTutor()),
                        request.defaultRoom(),
                        request.notes()
                )
        ));
    }

    @PostMapping("/{batchId}/deactivate")
    @PreAuthorize("hasAuthority('BATCH_MANAGE')")
    @Operation(summary = "Deactivate a batch")
    public ResponseEntity<BatchDtos.BatchDto> deactivateBatch(
            @PathVariable UUID batchId,
            @RequestBody(required = false) ReasonRequest request
    ) {
        return ResponseEntity.ok(batchService.deactivateBatch(
                batchId,
                request != null ? request.reason() : null
        ));
    }

    @PostMapping("/{batchId}/activate")
    @PreAuthorize("hasAuthority('BATCH_MANAGE')")
    @Operation(summary = "Reactivate an inactive batch")
    public ResponseEntity<BatchDtos.BatchDto> activateBatch(@PathVariable UUID batchId) {
        return ResponseEntity.ok(batchService.activateBatch(batchId));
    }

    @GetMapping("/{batchId}/enrollments")
    @PreAuthorize("hasAuthority('BATCH_VIEW_ALL') or hasAuthority('BATCH_VIEW_ASSIGNED')")
    @Operation(summary = "List student enrollments in a batch")
    public ResponseEntity<List<BatchDtos.EnrollmentDto>> listEnrollments(
            @PathVariable UUID batchId,
            @RequestParam(required = false) EnrollmentStatus status
    ) {
        return ResponseEntity.ok(batchService.listBatchEnrollments(batchId, status));
    }

    @PostMapping("/{batchId}/enrollments")
    @PreAuthorize("hasAuthority('BATCH_MANAGE')")
    @Operation(summary = "Enroll a student into a batch with an effective joining date")
    public ResponseEntity<BatchDtos.EnrollmentDto> enrollStudent(
            @PathVariable UUID batchId,
            @Valid @RequestBody EnrollStudentRequest request
    ) {
        BatchDtos.EnrollmentDto created = batchService.enrollStudent(
                batchId,
                request.studentId(),
                request.enrolledFrom(),
                request.notes(),
                Boolean.TRUE.equals(request.allowScheduleConflict())
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PostMapping("/{batchId}/enrollments/{studentId}/withdraw")
    @PreAuthorize("hasAuthority('BATCH_MANAGE')")
    @Operation(summary = "Withdraw a student from a batch effective on a date")
    public ResponseEntity<BatchDtos.EnrollmentDto> withdrawStudent(
            @PathVariable UUID batchId,
            @PathVariable UUID studentId,
            @RequestBody(required = false) WithdrawRequest request
    ) {
        return ResponseEntity.ok(batchService.withdrawStudent(
                batchId,
                studentId,
                request != null ? request.effectiveTo() : null,
                request != null ? request.notes() : null
        ));
    }

    @PostMapping("/{batchId}/enrollments/{studentId}/transfer")
    @PreAuthorize("hasAuthority('BATCH_MANAGE')")
    @Operation(summary = "Transfer a student to another batch starting on an effective date")
    public ResponseEntity<BatchDtos.EnrollmentDto> transferStudent(
            @PathVariable UUID batchId,
            @PathVariable UUID studentId,
            @Valid @RequestBody TransferStudentRequest request
    ) {
        return ResponseEntity.ok(batchService.transferStudent(
                batchId,
                request.targetBatchId(),
                studentId,
                request.effectiveDate(),
                request.notes(),
                Boolean.TRUE.equals(request.allowScheduleConflict())
        ));
    }

    public record CreateBatchRequest(
            @NotBlank @Size(min = 2, max = 160) String name,
            @Size(max = 64) String code,
            List<@Size(max = 80) String> subjects,
            @NotBlank @Size(min = 1, max = 64) String grade,
            Integer capacity,
            UUID assignedTutorId,
            @Size(max = 120) String defaultRoom,
            @Size(max = 500) String notes
    ) {
    }

    public record UpdateBatchRequest(
            @Size(min = 2, max = 160) String name,
            @Size(max = 64) String code,
            List<@Size(max = 80) String> subjects,
            @Size(min = 1, max = 64) String grade,
            Integer capacity,
            Boolean clearCapacity,
            UUID assignedTutorId,
            Boolean clearAssignedTutor,
            @Size(max = 120) String defaultRoom,
            @Size(max = 500) String notes
    ) {
    }

    public record ReasonRequest(@Size(max = 500) String reason) {
    }

    public record EnrollStudentRequest(
            @NotNull UUID studentId,
            LocalDate enrolledFrom,
            @Size(max = 500) String notes,
            Boolean allowScheduleConflict
    ) {
    }

    public record WithdrawRequest(LocalDate effectiveTo, @Size(max = 500) String notes) {
    }

    public record TransferStudentRequest(
            @NotNull UUID targetBatchId,
            @NotNull LocalDate effectiveDate,
            @Size(max = 500) String notes,
            Boolean allowScheduleConflict
    ) {
    }
}
