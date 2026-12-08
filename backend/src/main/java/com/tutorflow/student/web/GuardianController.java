package com.tutorflow.student.web;

import java.util.UUID;

import com.tutorflow.common.web.PageResponse;
import com.tutorflow.student.domain.GuardianConsentStatus;
import com.tutorflow.student.domain.GuardianStatus;
import com.tutorflow.student.service.GuardianService;
import com.tutorflow.student.service.StudentDtos;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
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
 * Tenant-scoped API for managing parents/guardians, messaging preferences, and consent tracking.
 */
@RestController
@RequestMapping("/api/v1/guardians")
@Tag(name = "Guardians", description = "Guardian directory, phone validation, WhatsApp preference, and consent tracking")
public class GuardianController {

    private final GuardianService guardianService;

    public GuardianController(GuardianService guardianService) {
        this.guardianService = guardianService;
    }

    @PostMapping
    @PreAuthorize("hasAuthority('STUDENT_REGISTER')")
    @Operation(summary = "Create a guardian record within the authenticated tuition centre")
    public ResponseEntity<StudentDtos.GuardianDto> createGuardian(
            @Valid @RequestBody CreateGuardianRequest request
    ) {
        StudentDtos.GuardianDto created = guardianService.createGuardian(
                new GuardianService.CreateGuardianCommand(
                        request.fullName(),
                        request.primaryPhone(),
                        request.secondaryPhone(),
                        request.email(),
                        request.whatsappEnabled(),
                        request.whatsappNumber(),
                        request.consentStatus(),
                        request.consentSource(),
                        request.preferredLanguage()
                )
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping
    @PreAuthorize("hasAuthority('STUDENT_VIEW_ALL') or hasAuthority('STUDENT_REGISTER')")
    @Operation(summary = "Search and filter guardians in the authenticated centre")
    public ResponseEntity<PageResponse<StudentDtos.GuardianDto>> listGuardians(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) GuardianConsentStatus consentStatus,
            @RequestParam(required = false) Boolean whatsappEnabled,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(guardianService.listGuardians(query, consentStatus, whatsappEnabled, page, size));
    }

    @GetMapping("/{guardianId}")
    @PreAuthorize("hasAuthority('STUDENT_VIEW_ALL') or hasAuthority('STUDENT_REGISTER')")
    @Operation(summary = "Get a guardian profile and all linked students (siblings)")
    public ResponseEntity<StudentDtos.GuardianDto> getGuardian(@PathVariable UUID guardianId) {
        return ResponseEntity.ok(guardianService.getGuardian(guardianId));
    }

    @PatchMapping("/{guardianId}")
    @PreAuthorize("hasAuthority('STUDENT_REGISTER')")
    @Operation(summary = "Update guardian phone numbers, WhatsApp preferences, or consent status")
    public ResponseEntity<StudentDtos.GuardianDto> updateGuardian(
            @PathVariable UUID guardianId,
            @Valid @RequestBody UpdateGuardianRequest request
    ) {
        return ResponseEntity.ok(guardianService.updateGuardian(
                guardianId,
                new GuardianService.UpdateGuardianCommand(
                        request.fullName(),
                        request.primaryPhone(),
                        request.secondaryPhone(),
                        request.email(),
                        request.whatsappEnabled(),
                        request.whatsappNumber(),
                        request.consentStatus(),
                        request.consentSource(),
                        request.preferredLanguage(),
                        request.status()
                )
        ));
    }

    public record CreateGuardianRequest(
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

    public record UpdateGuardianRequest(
            @Size(min = 2, max = 160) String fullName,
            @Size(min = 8, max = 32) String primaryPhone,
            @Size(max = 32) String secondaryPhone,
            @Email @Size(max = 255) String email,
            Boolean whatsappEnabled,
            @Size(max = 32) String whatsappNumber,
            GuardianConsentStatus consentStatus,
            @Size(max = 96) String consentSource,
            @Size(max = 16) String preferredLanguage,
            GuardianStatus status
    ) {
    }
}
