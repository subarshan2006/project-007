package com.tutorflow.notification.web;

import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.notification.service.NotificationDtos;
import com.tutorflow.notification.service.NotificationService;
import com.tutorflow.notification.service.ParentChatbotService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public Meta WhatsApp Business Cloud API webhook endpoint authenticated via
 * challenge verify token (GET) and constant-time HMAC-SHA256 X-Hub-Signature-256 (POST).
 */
@RestController
@RequestMapping("/api/v1/webhooks/whatsapp")
@Tag(name = "WhatsApp Webhooks", description = "Verified webhook verification, status ingestion & parent chatbot")
public class WhatsAppWebhookController {

    private final NotificationService notificationService;
    private final ParentChatbotService parentChatbotService;

    @Autowired
    public WhatsAppWebhookController(
            NotificationService notificationService,
            ParentChatbotService parentChatbotService
    ) {
        this.notificationService = notificationService;
        this.parentChatbotService = parentChatbotService;
    }

    public WhatsAppWebhookController(NotificationService notificationService) {
        this(notificationService, null);
    }

    @GetMapping
    @Operation(summary = "Meta Cloud API webhook verification handshake")
    public ResponseEntity<String> verifyChallenge(
            @RequestParam(name = "hub.mode", required = false) String mode,
            @RequestParam(name = "hub.verify_token", required = false) String verifyToken,
            @RequestParam(name = "hub.challenge", required = false) String challenge
    ) {
        if (!notificationService.verifyChallengeToken(mode, verifyToken)) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Invalid webhook verify token.");
        }
        return ResponseEntity.ok(challenge != null ? challenge : "");
    }

    @PostMapping
    @Operation(summary = "Ingest signed WhatsApp Cloud API delivery status webhooks & inbound parent chatbot messages")
    public ResponseEntity<NotificationDtos.WebhookProcessingSummary> receiveWebhook(
            @RequestHeader(name = "X-Hub-Signature-256", required = false) String signature,
            @RequestBody byte[] rawBody
    ) {
        if (!notificationService.verifyWebhookSignature(rawBody, signature)) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "Invalid WhatsApp webhook HMAC signature.");
        }
        NotificationDtos.WebhookProcessingSummary summary = notificationService.ingestWebhookPayload(rawBody);
        if (parentChatbotService != null) {
            parentChatbotService.handleInboundWebhookMessages(rawBody);
        }
        return ResponseEntity.ok(summary);
    }
}
