package com.tutorflow.identity.web;

import java.util.List;

import com.tutorflow.identity.service.AuthTokenDeliveryService;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Local development-only inbox helper allowing browser verification of activation and
 * password-reset tokens without an external SMTP server. Never registered in test or prod profiles.
 */
@RestController
@Profile("dev")
@RequestMapping("/api/v1/dev/auth-inbox")
public class DevAuthInboxController {

    private final AuthTokenDeliveryService tokenDeliveryService;

    public DevAuthInboxController(AuthTokenDeliveryService tokenDeliveryService) {
        this.tokenDeliveryService = tokenDeliveryService;
    }

    @GetMapping
    public ResponseEntity<List<AuthTokenDeliveryService.CapturedToken>> listByEmail(
            @RequestParam String email
    ) {
        return ResponseEntity.ok(tokenDeliveryService.listCapturedForEmail(email));
    }
}
