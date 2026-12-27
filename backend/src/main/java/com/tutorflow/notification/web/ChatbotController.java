package com.tutorflow.notification.web;

import java.util.UUID;

import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.notification.service.ParentChatbotService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/chatbot")
@Tag(name = "Parent WhatsApp Chatbot", description = "Verified parent self-service simulator & handover inbox")
public class ChatbotController {

    private final ParentChatbotService chatbotService;

    public ChatbotController(ParentChatbotService chatbotService) {
        this.chatbotService = chatbotService;
    }

    @PostMapping("/simulate")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('ATTENDANCE_VIEW_ALL') or hasAuthority('ACADEMICS_MANAGE')")
    @Operation(summary = "Simulate an inbound WhatsApp parent message safely in dev/sandbox mode without external messaging")
    public ResponseEntity<ParentChatbotService.InboundReplyDto> simulateInbound(
            @Valid @RequestBody SimulateMessageRequest req
    ) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        return ResponseEntity.ok(chatbotService.handleInboundMessage(tenantId, req.phone(), req.messageText(), false));
    }

    @GetMapping("/inbox")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('ATTENDANCE_VIEW_ALL') or hasAuthority('ACADEMICS_MANAGE')")
    @Operation(summary = "List open parent human-handover sessions and student leave requests")
    public ResponseEntity<ParentChatbotService.ChatbotInboxDto> getInbox() {
        return ResponseEntity.ok(chatbotService.getInbox());
    }

    @PostMapping("/handovers/{sessionId}/resolve")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('ATTENDANCE_VIEW_ALL') or hasAuthority('ACADEMICS_MANAGE')")
    @Operation(summary = "Resolve an open parent handover or meeting request")
    public ResponseEntity<ParentChatbotService.HandoverItemDto> resolveHandover(
            @PathVariable UUID sessionId,
            @RequestBody(required = false) ResolveHandoverRequest req
    ) {
        return ResponseEntity.ok(chatbotService.resolveHandover(sessionId, req != null ? req.replyNote() : null));
    }

    public record SimulateMessageRequest(@NotBlank String phone, @NotBlank String messageText) {
    }

    public record ResolveHandoverRequest(String replyNote) {
    }
}
