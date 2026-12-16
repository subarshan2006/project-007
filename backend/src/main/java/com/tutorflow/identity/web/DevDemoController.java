package com.tutorflow.identity.web;

import com.tutorflow.identity.service.AuthService;
import com.tutorflow.identity.service.DevDemoAuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Local development-only endpoint enabling one-click demo login into an active demo centre.
 * Never registered in test or prod profiles.
 */
@RestController
@Profile("dev")
@RequestMapping("/api/v1/dev/demo-login")
@Tag(name = "Dev Demo Auth", description = "Development-only instant demo login")
public class DevDemoController {

    private final DevDemoAuthService devDemoAuthService;

    public DevDemoController(DevDemoAuthService devDemoAuthService) {
        this.devDemoAuthService = devDemoAuthService;
    }

    @PostMapping
    @Operation(summary = "Sign in immediately as the local development demo Owner/Admin or Tutor")
    public ResponseEntity<AuthService.AuthSessionResponse> demoLogin(
            @RequestBody(required = false) DemoLoginRequest request,
            HttpServletRequest servletRequest
    ) {
        DevDemoAuthService.DemoRole role = request != null && request.role() != null
                ? request.role()
                : DevDemoAuthService.DemoRole.ADMIN;
        AuthService.AuthSessionResponse session = devDemoAuthService.loginAsDemo(
                role,
                extractClientIp(servletRequest),
                servletRequest.getHeader("User-Agent")
        );
        return ResponseEntity.ok(session);
    }

    private static String extractClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (StringUtils.hasText(forwarded)) {
            int commaIdx = forwarded.indexOf(',');
            return (commaIdx > 0 ? forwarded.substring(0, commaIdx) : forwarded).trim();
        }
        return request.getRemoteAddr();
    }

    public record DemoLoginRequest(DevDemoAuthService.DemoRole role) {
    }
}
