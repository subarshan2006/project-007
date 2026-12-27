package com.tutorflow.student.web;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.tutorflow.common.web.PageResponse;
import com.tutorflow.student.domain.GuardianConsentStatus;
import com.tutorflow.student.domain.GuardianRelationship;
import com.tutorflow.student.domain.StudentStatus;
import com.tutorflow.student.service.GuardianService;
import com.tutorflow.student.service.StudentDtos;
import com.tutorflow.student.service.StudentImportExportService;
import com.tutorflow.student.service.StudentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Tenant-scoped API for student registration, search, profile tabs, lifecycle transitions,
 * and student-guardian linking.
 */
@RestController
@RequestMapping("/api/v1/students")
@Tag(name = "Students", description = "Student CRUD, search/filter, lifecycle archival/rejoin, profile tabs, and guardian links")
public class StudentController {

    private final StudentService studentService;
    private final GuardianService guardianService;
    private final StudentImportExportService importExportService;

    public StudentController(
            StudentService studentService,
            GuardianService guardianService,
            StudentImportExportService importExportService
    ) {
        this.studentService = studentService;
        this.guardianService = guardianService;
        this.importExportService = importExportService;
    }

    @PostMapping
    @PreAuthorize("hasAuthority('STUDENT_REGISTER')")
    @Operation(summary = "Register a new student (with optional new or existing guardians)")
    public ResponseEntity<StudentDtos.StudentDto> createStudent(
            @Valid @RequestBody CreateStudentRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey
    ) {
        List<StudentService.InitialGuardianAttachment> attachments = request.guardians() == null
                ? List.of()
                : request.guardians().stream()
                .map(g -> new StudentService.InitialGuardianAttachment(
                        g.existingGuardianId(),
                        g.newGuardian() == null ? null : new GuardianService.CreateGuardianCommand(
                                g.newGuardian().fullName(),
                                g.newGuardian().primaryPhone(),
                                g.newGuardian().secondaryPhone(),
                                g.newGuardian().email(),
                                g.newGuardian().whatsappEnabled(),
                                g.newGuardian().whatsappNumber(),
                                g.newGuardian().consentStatus(),
                                g.newGuardian().consentSource(),
                                g.newGuardian().preferredLanguage()
                        ),
                        g.relationship(),
                        Boolean.TRUE.equals(g.primaryContact()),
                        g.receivesNotifications() == null || g.receivesNotifications()
                ))
                .toList();

        StudentDtos.StudentDto created = studentService.createStudent(
                new StudentService.CreateStudentCommand(
                        request.fullName(),
                        request.admissionNumber(),
                        request.schoolName(),
                        request.educationBoard(),
                        request.grade(),
                        request.subjects(),
                        request.assignedTutorId(),
                        request.joiningDate(),
                        request.dateOfBirth(),
                        request.alternativeContactNumber(),
                        request.preferredLanguage(),
                        request.notificationPreferences(),
                        request.notes(),
                        request.monthlyFeeAmount(),
                        request.feeDueDay(),
                        request.autoGenerateFee(),
                        attachments
                ),
                idempotencyKey
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping
    @PreAuthorize("hasAuthority('STUDENT_VIEW_ALL') or hasAuthority('STUDENT_VIEW_ASSIGNED')")
    @Operation(summary = "Search and filter students in the authenticated centre")
    public ResponseEntity<PageResponse<StudentDtos.StudentDto>> listStudents(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) StudentStatus status,
            @RequestParam(required = false) String grade,
            @RequestParam(required = false) String subject,
            @RequestParam(required = false) UUID batchId,
            @RequestParam(required = false) UUID tutorId,
            @RequestParam(required = false) String feeStatus,
            @RequestParam(required = false) String scope,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(studentService.listStudents(
                query, status, grade, subject, batchId, tutorId, feeStatus, scope, page, size));
    }

    @GetMapping("/duplicates")
    @PreAuthorize("hasAuthority('STUDENT_REGISTER') or hasAuthority('STUDENT_VIEW_ALL')")
    @Operation(summary = "Detect potential duplicate students by name or guardian WhatsApp/phone")
    public ResponseEntity<List<StudentDtos.DuplicateCandidate>> findDuplicates(
            @RequestParam(required = false) String fullName,
            @RequestParam(required = false) String phone
    ) {
        return ResponseEntity.ok(studentService.findDuplicateCandidates(fullName, phone));
    }

    @GetMapping("/import-template")
    @PreAuthorize("hasAuthority('STUDENT_REGISTER')")
    @Operation(summary = "Download CSV or XLSX bulk student import template")
    public ResponseEntity<byte[]> downloadImportTemplate(
            @RequestParam(defaultValue = "csv") String format
    ) {
        byte[] bytes = importExportService.buildImportTemplate(format);
        boolean isXlsx = "xlsx".equalsIgnoreCase(format);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(isXlsx
                ? "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                : "text/csv; charset=UTF-8"));
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(isXlsx ? "student-import-template.xlsx" : "student-import-template.csv")
                .build());
        return ResponseEntity.ok().headers(headers).body(bytes);
    }

    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('STUDENT_REGISTER')")
    @Operation(summary = "Bulk import students from CSV or XLSX with duplicate protection")
    public ResponseEntity<StudentDtos.ImportStudentsResponse> importStudents(
            @RequestParam("file") MultipartFile file,
            @RequestParam(defaultValue = "true") boolean skipDuplicates
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(importExportService.importStudents(file, skipDuplicates));
    }

    @GetMapping("/export")
    @PreAuthorize("hasAuthority('STUDENT_VIEW_ALL') or hasAuthority('STUDENT_VIEW_ASSIGNED')")
    @Operation(summary = "Export authorised student records as CSV or XLSX")
    public ResponseEntity<byte[]> exportStudents(
            @RequestParam(defaultValue = "csv") String format,
            @RequestParam(required = false) String query,
            @RequestParam(required = false) StudentStatus status,
            @RequestParam(required = false) String grade,
            @RequestParam(required = false) String subject,
            @RequestParam(required = false) UUID batchId,
            @RequestParam(required = false) UUID tutorId,
            @RequestParam(required = false) String feeStatus,
            @RequestParam(required = false) String scope
    ) {
        byte[] bytes = importExportService.exportStudents(
                format, query, status, grade, subject, batchId, tutorId, feeStatus, scope);
        boolean isXlsx = "xlsx".equalsIgnoreCase(format);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(isXlsx
                ? "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                : "text/csv; charset=UTF-8"));
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(isXlsx ? "students-export.xlsx" : "students-export.csv")
                .build());
        return ResponseEntity.ok().headers(headers).body(bytes);
    }

    @GetMapping("/{studentId}")
    @PreAuthorize("hasAuthority('STUDENT_VIEW_ALL') or hasAuthority('STUDENT_VIEW_ASSIGNED')")
    @Operation(summary = "Get student details and linked guardians")
    public ResponseEntity<StudentDtos.StudentDto> getStudent(@PathVariable UUID studentId) {
        return ResponseEntity.ok(studentService.getStudent(studentId));
    }

    @GetMapping("/{studentId}/profile")
    @PreAuthorize("hasAuthority('STUDENT_VIEW_ALL') or hasAuthority('STUDENT_VIEW_ASSIGNED')")
    @Operation(summary = "Get consolidated student profile with guardians, lifecycle history, and history tabs")
    public ResponseEntity<StudentDtos.StudentProfileResponse> getStudentProfile(@PathVariable UUID studentId) {
        return ResponseEntity.ok(studentService.getStudentProfile(studentId));
    }

    @PatchMapping("/{studentId}")
    @PreAuthorize("hasAuthority('STUDENT_REGISTER')")
    @Operation(summary = "Update student profile fields")
    public ResponseEntity<StudentDtos.StudentDto> updateStudent(
            @PathVariable UUID studentId,
            @Valid @RequestBody UpdateStudentRequest request
    ) {
        return ResponseEntity.ok(studentService.updateStudent(
                studentId,
                new StudentService.UpdateStudentCommand(
                        request.fullName(),
                        request.admissionNumber(),
                        request.schoolName(),
                        request.educationBoard(),
                        request.grade(),
                        request.subjects(),
                        request.assignedTutorId(),
                        request.joiningDate(),
                        request.dateOfBirth(),
                        request.alternativeContactNumber(),
                        request.preferredLanguage(),
                        request.notificationPreferences(),
                        request.notes(),
                        request.monthlyFeeAmount(),
                        request.feeDueDay(),
                        request.autoGenerateFee()
                )
        ));
    }

    @PostMapping("/{studentId}/deactivate")
    @PreAuthorize("hasAuthority('STUDENT_ARCHIVE')")
    @Operation(summary = "Mark an active student as inactive while preserving all records")
    public ResponseEntity<StudentDtos.StudentDto> deactivateStudent(
            @PathVariable UUID studentId,
            @RequestBody(required = false) LifecycleReasonRequest request
    ) {
        return ResponseEntity.ok(studentService.deactivateStudent(
                studentId,
                request != null ? request.reason() : null
        ));
    }

    @PostMapping("/{studentId}/archive")
    @PreAuthorize("hasAuthority('STUDENT_ARCHIVE')")
    @Operation(summary = "Soft-archive a student while retaining attendance, fee, and academic history")
    public ResponseEntity<StudentDtos.StudentDto> archiveStudent(
            @PathVariable UUID studentId,
            @RequestBody(required = false) LifecycleReasonRequest request
    ) {
        return ResponseEntity.ok(studentService.archiveStudent(
                studentId,
                request != null ? request.reason() : null
        ));
    }

    @PostMapping("/{studentId}/anonymize")
    @PreAuthorize("hasAuthority('STUDENT_ARCHIVE') and hasAuthority('CENTRE_MANAGE')")
    @Operation(summary = "Privacy compliance endpoint: anonymize student PII and unlink guardians while preserving immutable ledger/audit history")
    public ResponseEntity<StudentDtos.StudentDto> anonymizeStudent(
            @PathVariable UUID studentId,
            @RequestBody(required = false) LifecycleReasonRequest request
    ) {
        return ResponseEntity.ok(studentService.anonymizeStudent(
                studentId,
                request != null ? request.reason() : null
        ));
    }

    @PostMapping("/{studentId}/rejoin")
    @PreAuthorize("hasAuthority('STUDENT_ARCHIVE')")
    @Operation(summary = "Rejoin an inactive or archived student back into active status")
    public ResponseEntity<StudentDtos.StudentDto> rejoinStudent(
            @PathVariable UUID studentId,
            @RequestBody(required = false) RejoinStudentRequest request
    ) {
        return ResponseEntity.ok(studentService.rejoinStudent(
                studentId,
                request != null ? request.rejoinDate() : null,
                request != null ? request.reason() : null
        ));
    }

    @PostMapping("/{studentId}/guardians")
    @PreAuthorize("hasAuthority('STUDENT_REGISTER')")
    @Operation(summary = "Link an existing guardian to a student")
    public ResponseEntity<StudentDtos.LinkedGuardianSummary> linkGuardian(
            @PathVariable UUID studentId,
            @Valid @RequestBody LinkGuardianRequest request
    ) {
        StudentDtos.LinkedGuardianSummary linked = guardianService.linkGuardianToStudent(
                studentId,
                new GuardianService.LinkGuardianCommand(
                        request.guardianId(),
                        request.relationship(),
                        Boolean.TRUE.equals(request.primaryContact()),
                        request.receivesNotifications() == null || request.receivesNotifications()
                )
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(linked);
    }

    @PatchMapping("/{studentId}/guardians/{guardianId}")
    @PreAuthorize("hasAuthority('STUDENT_REGISTER')")
    @Operation(summary = "Update a student-guardian relationship or notification preference")
    public ResponseEntity<StudentDtos.LinkedGuardianSummary> updateGuardianLink(
            @PathVariable UUID studentId,
            @PathVariable UUID guardianId,
            @Valid @RequestBody UpdateGuardianLinkRequest request
    ) {
        return ResponseEntity.ok(guardianService.updateStudentGuardianLink(
                studentId,
                guardianId,
                new GuardianService.UpdateGuardianLinkCommand(
                        request.relationship(),
                        request.primaryContact(),
                        request.receivesNotifications()
                )
        ));
    }

    @DeleteMapping("/{studentId}/guardians/{guardianId}")
    @PreAuthorize("hasAuthority('STUDENT_REGISTER')")
    @Operation(summary = "Unlink a guardian from a student without deleting either record")
    public ResponseEntity<Void> unlinkGuardian(
            @PathVariable UUID studentId,
            @PathVariable UUID guardianId
    ) {
        guardianService.unlinkGuardianFromStudent(studentId, guardianId);
        return ResponseEntity.noContent().build();
    }

    public record InlineGuardianSpec(
            @NotBlank @Size(min = 2, max = 160) String fullName,
            @NotBlank @Size(min = 8, max = 32) String primaryPhone,
            @Size(max = 32) String secondaryPhone,
            @Email @Size(max = 255) String email,
            Boolean whatsappEnabled,
            @Size(max = 32) String whatsappNumber,
            GuardianConsentStatus consentStatus,
            @Size(max = 96) String consentSource,
            @Size(max = 16) String preferredLanguage
    ) {
    }

    public record InitialGuardianAttachmentRequest(
            UUID existingGuardianId,
            @Valid InlineGuardianSpec newGuardian,
            @NotNull GuardianRelationship relationship,
            Boolean primaryContact,
            Boolean receivesNotifications
    ) {
    }

    public record CreateStudentRequest(
            @NotBlank @Size(min = 2, max = 160) String fullName,
            @Size(max = 64) String admissionNumber,
            @Size(max = 160) String schoolName,
            @Size(max = 48) String educationBoard,
            @NotBlank @Size(min = 1, max = 64) String grade,
            List<@Size(max = 80) String> subjects,
            UUID assignedTutorId,
            @NotNull LocalDate joiningDate,
            LocalDate dateOfBirth,
            @Size(max = 32) String alternativeContactNumber,
            @Size(max = 16) String preferredLanguage,
            Map<String, Boolean> notificationPreferences,
            @Size(max = 500) String notes,
            @DecimalMin("0.00") BigDecimal monthlyFeeAmount,
            @Min(1) @Max(28) Integer feeDueDay,
            Boolean autoGenerateFee,
            @Valid List<InitialGuardianAttachmentRequest> guardians
    ) {
    }

    public record UpdateStudentRequest(
            @Size(min = 2, max = 160) String fullName,
            @Size(min = 1, max = 64) String admissionNumber,
            @Size(max = 160) String schoolName,
            @Size(max = 48) String educationBoard,
            @Size(min = 1, max = 64) String grade,
            List<@Size(max = 80) String> subjects,
            UUID assignedTutorId,
            LocalDate joiningDate,
            LocalDate dateOfBirth,
            @Size(max = 32) String alternativeContactNumber,
            @Size(max = 16) String preferredLanguage,
            Map<String, Boolean> notificationPreferences,
            @Size(max = 500) String notes,
            @DecimalMin("0.00") BigDecimal monthlyFeeAmount,
            @Min(1) @Max(28) Integer feeDueDay,
            Boolean autoGenerateFee
    ) {
    }

    public record LifecycleReasonRequest(@Size(max = 500) String reason) {
    }

    public record RejoinStudentRequest(LocalDate rejoinDate, @Size(max = 500) String reason) {
    }

    public record LinkGuardianRequest(
            @NotNull UUID guardianId,
            @NotNull GuardianRelationship relationship,
            Boolean primaryContact,
            Boolean receivesNotifications
    ) {
    }

    public record UpdateGuardianLinkRequest(
            GuardianRelationship relationship,
            Boolean primaryContact,
            Boolean receivesNotifications
    ) {
    }
}
