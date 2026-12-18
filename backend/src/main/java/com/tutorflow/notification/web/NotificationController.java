package com.tutorflow.notification.web;

import java.util.List;
import java.util.UUID;

import com.tutorflow.notification.domain.NotificationStatus;
import com.tutorflow.notification.domain.TemplateApprovalStatus;
import com.tutorflow.notification.service.NotificationDtos;
import com.tutorflow.notification.service.NotificationService;
import com.tutorflow.notification.service.NotificationWorkerService;
import com.tutorflow.notification.service.WhatsAppSessionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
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
 * Admin endpoints for managing WhatsApp templates, viewing notification delivery status,
 * triggering queue dispatch, and retrying failed deliveries.
 */
@RestController
@RequestMapping("/api/v1/notifications")
@Tag(name = "Notifications", description = "WhatsApp templates, async delivery logs, retry handling, and queue dispatch")
public class NotificationController {

    private final NotificationService notificationService;
    private final NotificationWorkerService workerService;
    private final WhatsAppSessionService whatsAppSessionService;

    public NotificationController(
            NotificationService notificationService,
            NotificationWorkerService workerService,
            WhatsAppSessionService whatsAppSessionService
    ) {
        this.notificationService = notificationService;
        this.workerService = workerService;
        this.whatsAppSessionService = whatsAppSessionService;
    }

    @GetMapping("/templates")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('SETTINGS_MANAGE') or hasAuthority('ATTENDANCE_VIEW_ALL')")
    @Operation(summary = "List centre WhatsApp notification templates")
    public ResponseEntity<List<NotificationDtos.TemplateDto>> listTemplates() {
        return ResponseEntity.ok(notificationService.listTemplates());
    }

    @PostMapping("/templates")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('SETTINGS_MANAGE')")
    @Operation(summary = "Create a WhatsApp notification template")
    public ResponseEntity<NotificationDtos.TemplateDto> createTemplate(
            @Valid @RequestBody CreateTemplateRequest request
    ) {
        NotificationDtos.TemplateDto created = notificationService.createTemplate(
                new NotificationService.CreateTemplateCommand(
                        request.code(),
                        request.name(),
                        request.providerTemplateName(),
                        request.languageCode(),
                        request.eventType(),
                        request.bodyTemplate(),
                        request.approvalStatus(),
                        request.active()
                )
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PatchMapping("/templates/{templateId}")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('SETTINGS_MANAGE')")
    @Operation(summary = "Update or approve/reject a WhatsApp template")
    public ResponseEntity<NotificationDtos.TemplateDto> updateTemplate(
            @PathVariable UUID templateId,
            @Valid @RequestBody UpdateTemplateRequest request
    ) {
        return ResponseEntity.ok(notificationService.updateTemplate(
                templateId,
                new NotificationService.UpdateTemplateCommand(
                        request.name(),
                        request.providerTemplateName(),
                        request.bodyTemplate(),
                        request.approvalStatus(),
                        request.active()
                )
        ));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('SETTINGS_MANAGE') or hasAuthority('ATTENDANCE_VIEW_ALL')")
    @Operation(summary = "Get WhatsApp delivery status dashboard and filtered notification logs")
    public ResponseEntity<NotificationDtos.DeliveryDashboardResponse> getDeliveryDashboard(
            @RequestParam(required = false) NotificationStatus status,
            @RequestParam(required = false) UUID studentId,
            @RequestParam(required = false) String eventType,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(notificationService.getDeliveryDashboard(status, studentId, eventType, page, size));
    }

    @PostMapping("/dispatch-now")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('SETTINGS_MANAGE')")
    @Operation(summary = "Immediately process pending absent outbox events and deliver queued WhatsApp notifications for this centre")
    public ResponseEntity<NotificationDtos.DispatchRunSummary> dispatchNow() {
        return ResponseEntity.ok(workerService.processCurrentTenantPending());
    }

    @PostMapping("/queue-students")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('SETTINGS_MANAGE')")
    @Operation(summary = "Queue a separate WhatsApp message for each selected student to their parent/guardian number")
    public ResponseEntity<NotificationDtos.QueueStudentMessagesSummary> queueStudentMessages(
            @Valid @RequestBody QueueStudentMessagesRequest request
    ) {
        return ResponseEntity.ok(workerService.queueOnlyForStudents(request.studentIds(), request.message()));
    }

    @PostMapping("/{notificationId}/retry")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('SETTINGS_MANAGE')")
    @Operation(summary = "Queue a failed notification for immediate retry after resolving recipient/template issues")
    public ResponseEntity<NotificationDtos.NotificationDto> retryFailed(@PathVariable UUID notificationId) {
        return ResponseEntity.ok(notificationService.retryFailedNotification(notificationId));
    }

    @GetMapping("/whatsapp/status")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('SETTINGS_MANAGE') or hasAuthority('ATTENDANCE_VIEW_ALL')")
    @Operation(summary = "Get current WhatsApp Web QR connection status for this centre")
    public ResponseEntity<NotificationDtos.WhatsAppSessionDto> getWhatsAppSessionStatus() {
        return ResponseEntity.ok(whatsAppSessionService.getCurrentTenantStatus());
    }

    @PostMapping("/whatsapp/connect")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('SETTINGS_MANAGE')")
    @Operation(summary = "Initiate or refresh WhatsApp Web QR connection for this centre")
    public ResponseEntity<NotificationDtos.WhatsAppSessionDto> connectWhatsAppQr() {
        return ResponseEntity.ok(whatsAppSessionService.connectCurrentTenant());
    }

    @PostMapping("/whatsapp/disconnect")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('SETTINGS_MANAGE')")
    @Operation(summary = "Disconnect linked WhatsApp Web QR session for this centre")
    public ResponseEntity<NotificationDtos.WhatsAppSessionDto> disconnectWhatsAppQr() {
        return ResponseEntity.ok(whatsAppSessionService.disconnectCurrentTenant());
    }

    @PostMapping("/whatsapp/test-send")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('SETTINGS_MANAGE')")
    @Operation(summary = "Send a direct test WhatsApp message using the connected QR session")
    public ResponseEntity<NotificationDtos.WhatsAppTestSendResponse> sendWhatsAppTest(
            @Valid @RequestBody WhatsAppTestSendRequest request
    ) {
        return ResponseEntity.ok(whatsAppSessionService.sendTestMessage(request.recipientPhone(), request.message()));
    }

    public record WhatsAppTestSendRequest(
            @NotBlank @Size(min = 8, max = 32) String recipientPhone,
            @NotBlank @Size(min = 1, max = 1000) String message
    ) {
    }

    public record QueueStudentMessagesRequest(
            @NotEmpty List<UUID> studentIds,
            @NotBlank @Size(min = 1, max = 1000) String message
    ) {
    }

    public record CreateTemplateRequest(
            @NotBlank @Size(min = 2, max = 96) String code,
            @NotBlank @Size(min = 2, max = 160) String name,
            @NotBlank @Size(min = 2, max = 160) String providerTemplateName,
            @Size(max = 16) String languageCode,
            @Size(max = 96) String eventType,
            @NotBlank @Size(min = 5, max = 1000) String bodyTemplate,
            TemplateApprovalStatus approvalStatus,
            Boolean active
    ) {
    }

    public record UpdateTemplateRequest(
            @Size(min = 2, max = 160) String name,
            @Size(min = 2, max = 160) String providerTemplateName,
            @Size(min = 5, max = 1000) String bodyTemplate,
            TemplateApprovalStatus approvalStatus,
            Boolean active
    ) {
    }
}
