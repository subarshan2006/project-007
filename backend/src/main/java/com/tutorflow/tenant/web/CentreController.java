package com.tutorflow.tenant.web;

import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.common.web.PageResponse;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tenant-scoped API for viewing and managing the authenticated user's tuition centre workspace.
 * Active tenant is strictly derived from the authenticated principal (never client-supplied IDs).
 */
@RestController
@RequestMapping("/api/v1/centre")
@Tag(name = "Centre", description = "Authenticated tuition centre workspace profile and audit endpoints")
public class CentreController {

    private final TenantService tenantService;

    public CentreController(TenantService tenantService) {
        this.tenantService = tenantService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('CENTRE_VIEW')")
    @Operation(summary = "Get active centre profile and settings")
    public ResponseEntity<TenantProfileDto> getCurrentCentre() {
        return ResponseEntity.ok(tenantService.getCurrentCentre());
    }

    @PatchMapping
    @PreAuthorize("hasAuthority('CENTRE_MANAGE')")
    @Operation(summary = "Update active centre profile, timezone, or baseline settings")
    public ResponseEntity<TenantProfileDto> updateCurrentCentre(
            @Valid @RequestBody UpdateCentreRequest request
    ) {
        TenantProfileDto updated = tenantService.updateCurrentCentre(
                new TenantService.UpdateCentreCommand(
                        request.name(),
                        request.ownerName(),
                        request.contactEmail(),
                        request.phone(),
                        request.address(),
                        request.timezone(),
                        request.currencyCode(),
                        request.attendanceLatePolicy(),
                        request.attendanceLeavePolicy(),
                        request.whatsappEnabled()
                )
        );
        return ResponseEntity.ok(updated);
    }

    @GetMapping("/audit-logs")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('USERS_MANAGE_TUTORS')")
    @Operation(summary = "List tenant-scoped security and centre audit logs")
    public ResponseEntity<PageResponse<AuditRecorder.AuditLogView>> listAuditLogs(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(tenantService.listCurrentCentreAuditLogs(page, size));
    }

    public record UpdateCentreRequest(
            @Size(min = 2, max = 160) String name,
            @Size(min = 2, max = 160) String ownerName,
            @Email @Size(max = 255) String contactEmail,
            @Size(min = 7, max = 32) String phone,
            @Size(min = 5, max = 500) String address,
            @Size(max = 64) String timezone,
            @Size(min = 3, max = 10) String currencyCode,
            @Size(max = 40) String attendanceLatePolicy,
            @Size(max = 40) String attendanceLeavePolicy,
            Boolean whatsappEnabled
    ) {
    }
}
