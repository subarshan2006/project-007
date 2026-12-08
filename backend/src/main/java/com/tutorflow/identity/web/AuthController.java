package com.tutorflow.identity.web;

import java.util.List;
import java.util.UUID;

import com.tutorflow.identity.security.AuthenticatedPrincipal;
import com.tutorflow.identity.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Authentication, tuition centre registration, session lifecycle, and password recovery APIs.
 */
@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentication", description = "Tuition centre registration, login, sessions, activation, and password reset")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register-centre")
    @Operation(summary = "Register a new tuition centre workspace and owner account")
    public ResponseEntity<AuthService.CentreRegistrationResponse> registerCentre(
            @Valid @RequestBody RegisterCentreRequest request,
            HttpServletRequest servletRequest
    ) {
        AuthService.CentreRegistrationResponse response = authService.registerCentre(
                new AuthService.RegisterCentreCommand(
                        request.centreName(),
                        request.centreCode(),
                        request.ownerFullName(),
                        request.email(),
                        request.phone(),
                        request.address(),
                        request.password(),
                        request.timezone(),
                        request.currencyCode()
                ),
                extractClientIp(servletRequest)
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/activate")
    @Operation(summary = "Activate a newly registered owner account and centre workspace")
    public ResponseEntity<AuthService.AccountActivationResponse> activate(
            @Valid @RequestBody ActivateAccountRequest request,
            HttpServletRequest servletRequest
    ) {
        return ResponseEntity.ok(authService.activateAccount(request.token(), extractClientIp(servletRequest)));
    }

    @PostMapping("/activate/resend")
    @Operation(summary = "Resend account activation token (anti-enumeration safe)")
    public ResponseEntity<AuthService.GenericMessageResponse> resendActivation(
            @Valid @RequestBody EmailRequest request,
            HttpServletRequest servletRequest
    ) {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(authService.resendActivation(request.email(), extractClientIp(servletRequest)));
    }

    @PostMapping("/login")
    @Operation(summary = "Authenticate owner or tutor and issue tenant-bound JWT + refresh token")
    public ResponseEntity<AuthService.AuthSessionResponse> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest servletRequest
    ) {
        AuthService.AuthSessionResponse response = authService.login(
                new AuthService.LoginCommand(request.email(), request.password(), request.tenantCode()),
                extractClientIp(servletRequest),
                servletRequest.getHeader("User-Agent")
        );
        return ResponseEntity.ok(response);
    }

    @PostMapping("/refresh")
    @Operation(summary = "Rotate refresh token and issue a new short-lived access token")
    public ResponseEntity<AuthService.AuthSessionResponse> refresh(
            @Valid @RequestBody RefreshRequest request
    ) {
        return ResponseEntity.ok(authService.refresh(request.refreshToken()));
    }

    @PostMapping("/logout")
    @Operation(summary = "Revoke the current authentication session immediately")
    public ResponseEntity<Void> logout(@AuthenticationPrincipal AuthenticatedPrincipal principal) {
        authService.logout(principal);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/logout-all")
    @Operation(summary = "Revoke all active sessions for the authenticated user")
    public ResponseEntity<Void> logoutAll(@AuthenticationPrincipal AuthenticatedPrincipal principal) {
        authService.logoutAll(principal);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/sessions")
    @Operation(summary = "List active concurrent sessions for the authenticated user")
    public ResponseEntity<List<AuthService.ActiveSessionView>> listSessions(
            @AuthenticationPrincipal AuthenticatedPrincipal principal
    ) {
        return ResponseEntity.ok(authService.listActiveSessions(principal));
    }

    @DeleteMapping("/sessions/{sessionId}")
    @Operation(summary = "Revoke one active session belonging to the authenticated user")
    public ResponseEntity<Void> revokeSession(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID sessionId
    ) {
        authService.revokeSession(principal, sessionId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/password-reset/request")
    @Operation(summary = "Request password reset token (anti-enumeration safe)")
    public ResponseEntity<AuthService.GenericMessageResponse> requestPasswordReset(
            @Valid @RequestBody EmailRequest request,
            HttpServletRequest servletRequest
    ) {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(authService.requestPasswordReset(request.email(), extractClientIp(servletRequest)));
    }

    @PostMapping("/password-reset/confirm")
    @Operation(summary = "Confirm password reset with single-use token and revoke active sessions")
    public ResponseEntity<AuthService.GenericMessageResponse> confirmPasswordReset(
            @Valid @RequestBody ConfirmPasswordResetRequest request,
            HttpServletRequest servletRequest
    ) {
        return ResponseEntity.ok(authService.confirmPasswordReset(
                request.token(),
                request.newPassword(),
                extractClientIp(servletRequest)
        ));
    }

    @GetMapping("/me")
    @Operation(summary = "Return current authenticated user profile, permissions, and resolved centre")
    public ResponseEntity<AuthService.MeResponse> me(@AuthenticationPrincipal AuthenticatedPrincipal principal) {
        return ResponseEntity.ok(authService.getCurrentUser(principal));
    }

    private static String extractClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (StringUtils.hasText(forwarded)) {
            int commaIdx = forwarded.indexOf(',');
            return (commaIdx > 0 ? forwarded.substring(0, commaIdx) : forwarded).trim();
        }
        return request.getRemoteAddr();
    }

    public record RegisterCentreRequest(
            @NotBlank @Size(min = 2, max = 160) String centreName,
            @Size(min = 4, max = 50) String centreCode,
            @NotBlank @Size(min = 2, max = 160) String ownerFullName,
            @NotBlank @Email @Size(max = 255) String email,
            @NotBlank @Size(min = 7, max = 32) String phone,
            @NotBlank @Size(min = 5, max = 500) String address,
            @NotBlank @Size(min = 8, max = 128) String password,
            @Size(max = 64) String timezone,
            @Size(min = 3, max = 10) String currencyCode
    ) {
    }

    public record ActivateAccountRequest(@NotBlank @Size(max = 256) String token) {
    }

    public record EmailRequest(@NotBlank @Email @Size(max = 255) String email) {
    }

    public record LoginRequest(
            @NotBlank @Email @Size(max = 255) String email,
            @NotBlank @Size(min = 1, max = 128) String password,
            @Size(max = 64) String tenantCode
    ) {
    }

    public record RefreshRequest(@NotBlank @Size(max = 256) String refreshToken) {
    }

    public record ConfirmPasswordResetRequest(
            @NotBlank @Size(max = 256) String token,
            @NotBlank @Size(min = 8, max = 128) String newPassword
    ) {
    }
}
