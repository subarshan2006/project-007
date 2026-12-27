package com.tutorflow.identity.web;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.tutorflow.identity.domain.PermissionOverrideEffect;
import com.tutorflow.identity.security.AuthenticatedPrincipal;
import com.tutorflow.identity.service.TutorAccountService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Sprint 4 endpoints for managing centre tutor accounts, granular permission overrides,
 * solo-teacher dual-mode enablement, and safe tutor deactivation/reassignment.
 */
@RestController
@RequestMapping("/api/v1/centre")
@Tag(name = "Tutor Access & Permissions", description = "Tutor account provisioning, granular permission groups, batch assignment sync, and safe deactivation")
public class TutorAccountController {

    private final TutorAccountService tutorAccountService;

    public TutorAccountController(TutorAccountService tutorAccountService) {
        this.tutorAccountService = tutorAccountService;
    }

    @GetMapping("/permissions")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('USERS_MANAGE_TUTORS')")
    @Operation(summary = "List the 9 permission groups, 22 granular permissions, and baseline system roles")
    public ResponseEntity<TutorAccountService.PermissionCatalogDto> getPermissionCatalog() {
        return ResponseEntity.ok(tutorAccountService.getPermissionCatalog());
    }

    @GetMapping("/tutors")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('USERS_MANAGE_TUTORS')")
    @Operation(summary = "List centre user/tutor accounts with roles, granular overrides, and assigned batches")
    public ResponseEntity<List<TutorAccountService.TutorAccountDto>> listTutorAccounts() {
        return ResponseEntity.ok(tutorAccountService.listTutorAccounts());
    }

    @PostMapping("/tutors")
    @PreAuthorize("hasAuthority('USERS_MANAGE_TUTORS') or hasAuthority('CENTRE_MANAGE')")
    @Operation(summary = "Create a tutor account with roles, optional permission overrides, and batch assignments")
    public ResponseEntity<TutorAccountService.TutorAccountDto> createTutorAccount(
            @AuthenticationPrincipal AuthenticatedPrincipal actor,
            @Valid @RequestBody CreateTutorAccountRequest request
    ) {
        List<TutorAccountService.PermissionOverrideItemDto> overrides = request.permissionOverrides() == null
                ? List.of()
                : request.permissionOverrides().stream()
                .map(o -> new TutorAccountService.PermissionOverrideItemDto(o.permissionCode(), o.effect()))
                .toList();

        TutorAccountService.TutorAccountDto created = tutorAccountService.createTutorAccount(
                actor,
                new TutorAccountService.CreateTutorAccountCommand(
                        request.fullName(),
                        request.email(),
                        request.phone(),
                        request.password(),
                        request.subjects(),
                        request.roles(),
                        overrides,
                        request.assignBatchIds()
                )
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PostMapping("/tutors/enable-self")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('USERS_MANAGE_TUTORS')")
    @Operation(summary = "Enable Tutor Mode profile and role for the currently signed-in owner/admin")
    public ResponseEntity<TutorAccountService.TutorAccountDto> enableSelfAsTutor(
            @AuthenticationPrincipal AuthenticatedPrincipal actor,
            @RequestBody(required = false) EnableSelfRequest request
    ) {
        return ResponseEntity.ok(tutorAccountService.enableSelfAsTutor(
                actor,
                request != null ? request.subjects() : null
        ));
    }

    @PatchMapping("/tutors/{userId}")
    @PreAuthorize("hasAuthority('USERS_MANAGE_TUTORS') or hasAuthority('CENTRE_MANAGE')")
    @Operation(summary = "Update staff/tutor profile name, phone, and subjects")
    public ResponseEntity<TutorAccountService.TutorAccountDto> updateTutorProfile(
            @AuthenticationPrincipal AuthenticatedPrincipal actor,
            @PathVariable UUID userId,
            @Valid @RequestBody UpdateTutorProfileRequest request
    ) {
        return ResponseEntity.ok(tutorAccountService.updateTutorProfile(
                actor,
                userId,
                new TutorAccountService.UpdateTutorProfileCommand(
                        request.fullName(),
                        request.phone(),
                        request.subjects()
                )
        ));
    }

    @PutMapping("/tutors/{userId}/permissions")
    @PreAuthorize("hasAuthority('USERS_MANAGE_TUTORS') or hasAuthority('CENTRE_MANAGE')")
    @Operation(summary = "Update a member's roles and explicit GRANT/REVOKE permission overrides")
    public ResponseEntity<TutorAccountService.TutorAccountDto> updateTutorPermissions(
            @AuthenticationPrincipal AuthenticatedPrincipal actor,
            @PathVariable UUID userId,
            @Valid @RequestBody UpdatePermissionsRequest request
    ) {
        List<TutorAccountService.PermissionOverrideItemDto> overrides = request.permissionOverrides() == null
                ? List.of()
                : request.permissionOverrides().stream()
                .map(o -> new TutorAccountService.PermissionOverrideItemDto(o.permissionCode(), o.effect()))
                .toList();

        return ResponseEntity.ok(tutorAccountService.updateTutorPermissions(
                actor,
                userId,
                new TutorAccountService.UpdatePermissionsCommand(request.roles(), overrides)
        ));
    }

    @PutMapping("/tutors/{userId}/batches")
    @PreAuthorize("hasAuthority('BATCH_MANAGE') or hasAuthority('USERS_MANAGE_TUTORS')")
    @Operation(summary = "Sync assigned batches for a tutor")
    public ResponseEntity<TutorAccountService.TutorAccountDto> syncTutorBatches(
            @AuthenticationPrincipal AuthenticatedPrincipal actor,
            @PathVariable UUID userId,
            @Valid @RequestBody SyncTutorBatchesRequest request
    ) {
        return ResponseEntity.ok(tutorAccountService.syncTutorBatchAssignments(actor, userId, request.batchIds()));
    }

    @PostMapping("/tutors/{userId}/disable")
    @PreAuthorize("hasAuthority('USERS_MANAGE_TUTORS') or hasAuthority('CENTRE_MANAGE')")
    @Operation(summary = "Disable a tutor account immediately while cleanly reassigning or clearing pending batches/sessions")
    public ResponseEntity<TutorAccountService.DisableTutorResultDto> disableTutorAccount(
            @AuthenticationPrincipal AuthenticatedPrincipal actor,
            @PathVariable UUID userId,
            @RequestBody(required = false) DisableTutorRequest request
    ) {
        return ResponseEntity.ok(tutorAccountService.disableTutorAccount(
                actor,
                userId,
                request != null ? request.replacementTutorId() : null
        ));
    }

    @PostMapping("/tutors/{userId}/reactivate")
    @PreAuthorize("hasAuthority('USERS_MANAGE_TUTORS') or hasAuthority('CENTRE_MANAGE')")
    @Operation(summary = "Reactivate a previously disabled tutor account")
    public ResponseEntity<TutorAccountService.TutorAccountDto> reactivateTutorAccount(
            @AuthenticationPrincipal AuthenticatedPrincipal actor,
            @PathVariable UUID userId
    ) {
        return ResponseEntity.ok(tutorAccountService.reactivateTutorAccount(actor, userId));
    }

    public record OverrideRequestItem(
            @NotBlank String permissionCode,
            @NotNull PermissionOverrideEffect effect
    ) {
    }

    public record CreateTutorAccountRequest(
            @NotBlank @Size(min = 2, max = 160) String fullName,
            @NotBlank @Email @Size(max = 255) String email,
            @Size(max = 32) String phone,
            @Size(min = 8, max = 128) String password,
            List<@Size(max = 80) String> subjects,
            Set<String> roles,
            @Valid List<OverrideRequestItem> permissionOverrides,
            List<UUID> assignBatchIds
    ) {
    }

    public record EnableSelfRequest(List<@Size(max = 80) String> subjects) {
    }

    public record UpdatePermissionsRequest(
            Set<String> roles,
            @Valid List<OverrideRequestItem> permissionOverrides
    ) {
    }

    public record SyncTutorBatchesRequest(List<UUID> batchIds) {
    }

    public record DisableTutorRequest(UUID replacementTutorId) {
    }

    public record UpdateTutorProfileRequest(
            @Size(min = 2, max = 160) String fullName,
            @Size(max = 32) String phone,
            List<@Size(max = 80) String> subjects
    ) {
    }
}
