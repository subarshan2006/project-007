package com.tutorflow.identity.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.common.config.AuthProperties;
import com.tutorflow.common.config.SingleCentreProperties;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.error.GlobalExceptionHandler;
import com.tutorflow.identity.domain.AuthSession;
import com.tutorflow.identity.domain.AuthToken;
import com.tutorflow.identity.domain.AuthTokenType;
import com.tutorflow.identity.domain.MembershipStatus;
import com.tutorflow.identity.domain.Role;
import com.tutorflow.identity.domain.TenantMembership;
import com.tutorflow.identity.domain.User;
import com.tutorflow.identity.domain.UserRole;
import com.tutorflow.identity.domain.UserStatus;
import com.tutorflow.identity.repository.AuthSessionRepository;
import com.tutorflow.identity.repository.AuthTokenRepository;
import com.tutorflow.identity.repository.RoleRepository;
import com.tutorflow.identity.repository.TenantMembershipRepository;
import com.tutorflow.identity.repository.UserRepository;
import com.tutorflow.identity.repository.UserRoleRepository;
import com.tutorflow.identity.security.AuthenticatedPrincipal;
import com.tutorflow.identity.security.JwtService;
import com.tutorflow.identity.security.RateLimiterService;
import com.tutorflow.identity.security.TokenHashUtil;
import com.tutorflow.identity.security.UserAuthorityResolver;
import com.tutorflow.tenant.domain.TenantStatus;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Core Sprint 1 authentication and tuition centre onboarding service.
 */
@Service
public class AuthService {

    private static final String GENERIC_RESET_MESSAGE =
            "If an active account exists for that email, password reset instructions have been sent.";
    private static final String GENERIC_RESEND_MESSAGE =
            "If an unactivated account matches that email, a fresh activation link has been sent.";

    private final TenantService tenantService;
    private final UserRepository userRepository;
    private final TenantMembershipRepository membershipRepository;
    private final RoleRepository roleRepository;
    private final UserRoleRepository userRoleRepository;
    private final AuthSessionRepository sessionRepository;
    private final AuthTokenRepository tokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final UserAuthorityResolver authorityResolver;
    private final RateLimiterService rateLimiterService;
    private final AuditRecorder auditRecorder;
    private final AuthTokenDeliveryService tokenDeliveryService;
    private final AuthProperties authProperties;
    private final SingleCentreProperties singleCentreProperties;
    private final Clock clock;

    public AuthService(
            TenantService tenantService,
            UserRepository userRepository,
            TenantMembershipRepository membershipRepository,
            RoleRepository roleRepository,
            UserRoleRepository userRoleRepository,
            AuthSessionRepository sessionRepository,
            AuthTokenRepository tokenRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            UserAuthorityResolver authorityResolver,
            RateLimiterService rateLimiterService,
            AuditRecorder auditRecorder,
            AuthTokenDeliveryService tokenDeliveryService,
            AuthProperties authProperties,
            ObjectProvider<SingleCentreProperties> singleCentrePropertiesProvider,
            Clock clock
    ) {
        this.tenantService = tenantService;
        this.userRepository = userRepository;
        this.membershipRepository = membershipRepository;
        this.roleRepository = roleRepository;
        this.userRoleRepository = userRoleRepository;
        this.sessionRepository = sessionRepository;
        this.tokenRepository = tokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.authorityResolver = authorityResolver;
        this.rateLimiterService = rateLimiterService;
        this.auditRecorder = auditRecorder;
        this.tokenDeliveryService = tokenDeliveryService;
        this.authProperties = authProperties;
        this.singleCentreProperties = singleCentrePropertiesProvider != null
                ? singleCentrePropertiesProvider.getIfAvailable()
                : null;
        this.clock = clock;
    }

    @Transactional
    public CentreRegistrationResponse registerCentre(RegisterCentreCommand cmd, String clientIp) {
        if (singleCentreProperties != null && singleCentreProperties.enabled() && tenantService.countCentres() > 0) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "This workspace is configured for a single tuition centre. Ask the centre admin to add staff accounts."
            );
        }
        rateLimiterService.checkAndRecord(
                "register:ip:" + normalizeIp(clientIp),
                authProperties.rateLimit().registrationMaxAttempts(),
                authProperties.rateLimit().windowSeconds()
        );

        String normalizedEmail = normalizeEmail(cmd.email());
        validatePasswordStrength(cmd.password());

        if (userRepository.findByEmailIgnoreCase(normalizedEmail).isPresent()) {
            throw new ApiException(ErrorCode.CONFLICT, "An account with this email address is already registered.");
        }

        TenantProfileDto tenant = tenantService.createPendingCentre(
                new TenantService.RegisterCentreCommand(
                        cmd.centreName(),
                        cmd.centreCode(),
                        cmd.ownerFullName(),
                        normalizedEmail,
                        cmd.phone(),
                        cmd.address(),
                        cmd.timezone(),
                        cmd.currencyCode()
                )
        );

        User owner = new User();
        owner.setEmail(normalizedEmail);
        owner.setFullName(cmd.ownerFullName().trim());
        owner.setPhone(cmd.phone().trim());
        owner.setPasswordHash(passwordEncoder.encode(cmd.password()));
        owner.setStatus(UserStatus.PENDING_ACTIVATION);
        owner.setEmailVerified(false);
        User savedOwner = userRepository.save(owner);

        TenantMembership membership = new TenantMembership();
        membership.setTenantId(tenant.id());
        membership.setUserId(savedOwner.getId());
        membership.setStatus(MembershipStatus.ACTIVE);
        membership.setOwner(true);
        membershipRepository.save(membership);

        Role adminRole = roleRepository.findByCode("CENTRE_ADMIN")
                .orElseThrow(() -> new IllegalStateException("System role CENTRE_ADMIN is missing."));
        UserRole userRole = new UserRole();
        userRole.setTenantId(tenant.id());
        userRole.setUserId(savedOwner.getId());
        userRole.setRoleId(adminRole.getId());
        userRoleRepository.save(userRole);

        String rawActivationToken = issueAuthToken(
                savedOwner.getId(),
                tenant.id(),
                normalizedEmail,
                tenant.code(),
                AuthTokenType.EMAIL_ACTIVATION,
                clock.instant().plus(authProperties.activationTokenTtlHours(), ChronoUnit.HOURS)
        );

        auditRecorder.record(
                tenant.id(),
                savedOwner.getId(),
                "CENTRE_REGISTERED",
                "TENANT",
                tenant.id().toString(),
                null,
                Map.of(
                        "tenantCode", tenant.code(),
                        "centreName", tenant.name(),
                        "timezone", tenant.timezone(),
                        "ownerEmail", normalizedEmail,
                        "status", tenant.status().name()
                )
        );

        return new CentreRegistrationResponse(
                tenant.id(),
                tenant.code(),
                tenant.name(),
                tenant.timezone(),
                savedOwner.getId(),
                savedOwner.getEmail(),
                savedOwner.getStatus().name(),
                true,
                authProperties.exposeDevTokens() ? rawActivationToken : null
        );
    }

    @Transactional
    public AccountActivationResponse activateAccount(String rawToken, String clientIp) {
        rateLimiterService.checkAndRecord(
                "activate:ip:" + normalizeIp(clientIp),
                authProperties.rateLimit().tokenVerifyMaxAttempts(),
                authProperties.rateLimit().windowSeconds()
        );

        Instant now = clock.instant();
        String hash = TokenHashUtil.sha256Hex(rawToken.trim());
        AuthToken token = tokenRepository.findByTokenHashAndTokenType(hash, AuthTokenType.EMAIL_ACTIVATION)
                .orElseThrow(() -> new ApiException(
                        ErrorCode.VALIDATION_ERROR,
                        "Activation token is invalid or has expired."
                ));

        if (token.getConsumedAt() != null || !token.getExpiresAt().isAfter(now)) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Activation token is invalid or has expired.");
        }

        User user = userRepository.findById(token.getUserId())
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "User account not found."));
        if (user.getStatus() == UserStatus.DISABLED) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Disabled accounts cannot be self-activated.");
        }

        UUID tenantId = resolveTenantIdForToken(token, user.getId());
        tenantService.activateIfPending(tenantId, user.getId());

        user.setStatus(UserStatus.ACTIVE);
        user.setEmailVerified(true);
        userRepository.save(user);

        token.setConsumedAt(now);
        tokenRepository.save(token);

        auditRecorder.record(
                tenantId,
                user.getId(),
                "ACCOUNT_ACTIVATED",
                "USER",
                user.getId().toString(),
                Map.of("status", UserStatus.PENDING_ACTIVATION.name()),
                Map.of("status", UserStatus.ACTIVE.name(), "emailVerified", true)
        );

        TenantProfileDto tenant = tenantService.findSummary(tenantId).orElseThrow();
        return new AccountActivationResponse(true, user.getEmail(), tenant.code(), tenant.name());
    }

    @Transactional
    public GenericMessageResponse resendActivation(String email, String clientIp) {
        String normalizedEmail = normalizeEmail(email);
        int window = authProperties.rateLimit().windowSeconds();
        rateLimiterService.checkAndRecord("resend:ip:" + normalizeIp(clientIp),
                authProperties.rateLimit().resetRequestMaxAttempts(), window);
        rateLimiterService.checkAndRecord("resend:email:" + normalizedEmail,
                authProperties.rateLimit().resetRequestMaxAttempts(), window);

        userRepository.findByEmailIgnoreCase(normalizedEmail).ifPresent(user -> {
            if (user.getStatus() != UserStatus.PENDING_ACTIVATION) {
                return;
            }
            membershipRepository.findByUserIdAndStatus(user.getId(), MembershipStatus.ACTIVE).stream()
                    .findFirst()
                    .flatMap(m -> tenantService.findSummary(m.getTenantId()))
                    .ifPresent(tenant -> {
                        if (tenant.status() == TenantStatus.SUSPENDED) {
                            return;
                        }
                        issueAuthToken(
                                user.getId(),
                                tenant.id(),
                                user.getEmail(),
                                tenant.code(),
                                AuthTokenType.EMAIL_ACTIVATION,
                                clock.instant().plus(authProperties.activationTokenTtlHours(), ChronoUnit.HOURS)
                        );
                    });
        });

        return new GenericMessageResponse(GENERIC_RESEND_MESSAGE);
    }

    @Transactional
    public AuthSessionResponse login(LoginCommand cmd, String clientIp, String userAgent) {
        String normalizedEmail = normalizeEmail(cmd.email());
        String ip = normalizeIp(clientIp);
        int window = authProperties.rateLimit().windowSeconds();
        int maxEmailAttempts = authProperties.rateLimit().loginMaxAttempts();
        int maxIpAttempts = maxEmailAttempts * 3;

        rateLimiterService.checkAllowed("login:email:" + normalizedEmail, maxEmailAttempts, window);
        rateLimiterService.checkAllowed("login:ip:" + ip, maxIpAttempts, window);

        Optional<User> userOpt = userRepository.findByEmailIgnoreCase(normalizedEmail);
        if (userOpt.isEmpty() || !passwordEncoder.matches(cmd.password(), userOpt.get().getPasswordHash())) {
            rateLimiterService.recordAttempt("login:email:" + normalizedEmail, window);
            rateLimiterService.recordAttempt("login:ip:" + ip, window);
            userOpt.ifPresent(u -> recordFailedLoginAudit(u.getId(), "INVALID_CREDENTIALS", ip));
            throw new ApiException(ErrorCode.UNAUTHORIZED, "Invalid email or password.");
        }

        User user = userOpt.get();
        if (user.getStatus() == UserStatus.PENDING_ACTIVATION) {
            recordFailedLoginAudit(user.getId(), "ACCOUNT_PENDING_ACTIVATION", ip);
            throw new ApiException(
                    ErrorCode.FORBIDDEN,
                    "Account is pending activation. Please verify your account before signing in."
            );
        }
        if (user.getStatus() == UserStatus.DISABLED) {
            recordFailedLoginAudit(user.getId(), "ACCOUNT_DISABLED", ip);
            throw new ApiException(
                    ErrorCode.FORBIDDEN,
                    "This user account has been disabled. Contact your tuition centre administrator."
            );
        }

        TenantMembership membership = resolveMembershipForLogin(user.getId(), cmd.tenantCode(), ip);
        TenantProfileDto tenant = tenantService.findSummary(membership.getTenantId())
                .orElseThrow(() -> new ApiException(ErrorCode.FORBIDDEN, "Tuition centre workspace not found."));

        if (tenant.status() == TenantStatus.SUSPENDED) {
            auditRecorder.recordInNewTransaction(
                    tenant.id(),
                    user.getId(),
                    "LOGIN_FAILED",
                    "AUTH_SESSION",
                    user.getId().toString(),
                    null,
                    Map.of("reason", "TENANT_SUSPENDED", "ipAddress", ip)
            );
            throw new ApiException(
                    ErrorCode.FORBIDDEN,
                    "This tuition centre workspace is suspended. Please contact platform support."
            );
        }
        if (tenant.status() == TenantStatus.PENDING_ACTIVATION) {
            auditRecorder.recordInNewTransaction(
                    tenant.id(),
                    user.getId(),
                    "LOGIN_FAILED",
                    "AUTH_SESSION",
                    user.getId().toString(),
                    null,
                    Map.of("reason", "TENANT_PENDING_ACTIVATION", "ipAddress", ip)
            );
            throw new ApiException(
                    ErrorCode.FORBIDDEN,
                    "Tuition centre workspace activation is still pending."
            );
        }

        rateLimiterService.reset("login:email:" + normalizedEmail);

        Instant now = clock.instant();
        user.setLastLoginAt(now);
        userRepository.save(user);

        String rawRefreshToken = TokenHashUtil.generateOpaqueToken();
        AuthSession session = new AuthSession();
        session.setId(UUID.randomUUID());
        session.setTenantId(tenant.id());
        session.setUserId(user.getId());
        session.setRefreshTokenHash(TokenHashUtil.sha256Hex(rawRefreshToken));
        session.setUserAgent(truncate(userAgent, 255));
        session.setIpAddress(truncate(ip, 64));
        session.setExpiresAt(now.plus(authProperties.refreshTokenTtlDays(), ChronoUnit.DAYS));
        session.setLastUsedAt(now);
        AuthSession savedSession = sessionRepository.save(session);

        auditRecorder.record(
                tenant.id(),
                user.getId(),
                "LOGIN_SUCCEEDED",
                "AUTH_SESSION",
                savedSession.getId().toString(),
                null,
                Map.of("sessionId", savedSession.getId().toString(), "ipAddress", ip)
        );

        return buildSessionResponse(user, membership, tenant, savedSession, rawRefreshToken);
    }

    @Transactional
    public AuthSessionResponse refresh(String rawRefreshToken) {
        if (!StringUtils.hasText(rawRefreshToken)) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "Refresh token is required.");
        }
        Instant now = clock.instant();
        String hash = TokenHashUtil.sha256Hex(rawRefreshToken.trim());

        Optional<AuthSession> sessionOpt = sessionRepository.findByRefreshTokenHash(hash);
        if (sessionOpt.isEmpty()) {
            // Detect replay of an already-rotated refresh token and revoke the compromised session
            sessionRepository.findByPreviousRefreshTokenHash(hash).ifPresent(compromised -> {
                if (compromised.getRevokedAt() == null) {
                    compromised.setRevokedAt(now);
                    compromised.setRevocationReason("REFRESH_REUSE");
                    sessionRepository.save(compromised);
                }
            });
            throw new ApiException(ErrorCode.UNAUTHORIZED, "Refresh token is invalid or expired.");
        }

        AuthSession session = sessionOpt.get();
        if (session.getRevokedAt() != null || !session.getExpiresAt().isAfter(now)) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "Session has expired or been revoked.");
        }

        User user = userRepository.findById(session.getUserId())
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "User account no longer exists."));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new ApiException(ErrorCode.FORBIDDEN, "User account is disabled or inactive.");
        }

        TenantMembership membership = membershipRepository.findByTenantIdAndUserId(session.getTenantId(), user.getId())
                .orElseThrow(() -> new ApiException(ErrorCode.FORBIDDEN, "Workspace membership not found."));
        if (membership.getStatus() != MembershipStatus.ACTIVE) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Workspace membership is suspended or revoked.");
        }

        TenantProfileDto tenant = tenantService.findSummary(session.getTenantId())
                .orElseThrow(() -> new ApiException(ErrorCode.FORBIDDEN, "Tuition centre workspace not found."));
        if (tenant.status() != TenantStatus.ACTIVE) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Tuition centre workspace is suspended.");
        }

        String nextRefreshToken = TokenHashUtil.generateOpaqueToken();
        session.setPreviousRefreshTokenHash(session.getRefreshTokenHash());
        session.setRefreshTokenHash(TokenHashUtil.sha256Hex(nextRefreshToken));
        session.setLastUsedAt(now);
        AuthSession updated = sessionRepository.save(session);

        return buildSessionResponse(user, membership, tenant, updated, nextRefreshToken);
    }

    @Transactional
    public void logout(AuthenticatedPrincipal principal) {
        Instant now = clock.instant();
        sessionRepository.findByIdAndTenantIdAndUserId(
                principal.sessionId(),
                principal.tenantId(),
                principal.userId()
        ).ifPresent(session -> {
            if (session.getRevokedAt() == null) {
                session.setRevokedAt(now);
                session.setRevocationReason("USER_LOGOUT");
                sessionRepository.save(session);
                auditRecorder.record(
                        principal.tenantId(),
                        principal.userId(),
                        "LOGOUT",
                        "AUTH_SESSION",
                        session.getId().toString(),
                        null,
                        Map.of("reason", "USER_LOGOUT")
                );
            }
        });
    }

    @Transactional
    public void logoutAll(AuthenticatedPrincipal principal) {
        Instant now = clock.instant();
        List<AuthSession> activeSessions = sessionRepository.findByUserIdAndRevokedAtIsNull(principal.userId());
        for (AuthSession session : activeSessions) {
            session.setRevokedAt(now);
            session.setRevocationReason("LOGOUT_ALL");
        }
        sessionRepository.saveAll(activeSessions);

        auditRecorder.record(
                principal.tenantId(),
                principal.userId(),
                "LOGOUT_ALL",
                "USER",
                principal.userId().toString(),
                null,
                Map.of("revokedCount", activeSessions.size())
        );
    }

    @Transactional(readOnly = true)
    public List<ActiveSessionView> listActiveSessions(AuthenticatedPrincipal principal) {
        Instant now = clock.instant();
        return sessionRepository
                .findByTenantIdAndUserIdAndRevokedAtIsNullAndExpiresAtAfterOrderByCreatedAtDesc(
                        principal.tenantId(),
                        principal.userId(),
                        now
                )
                .stream()
                .map(s -> new ActiveSessionView(
                        s.getId(),
                        s.getUserAgent(),
                        s.getIpAddress(),
                        s.getCreatedAt(),
                        s.getLastUsedAt(),
                        s.getExpiresAt(),
                        s.getId().equals(principal.sessionId())
                ))
                .toList();
    }

    @Transactional
    public void revokeSession(AuthenticatedPrincipal principal, UUID targetSessionId) {
        AuthSession session = sessionRepository
                .findByIdAndTenantIdAndUserId(targetSessionId, principal.tenantId(), principal.userId())
                .orElseThrow(() -> new ApiException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Active session not found in your workspace."
                ));

        if (session.getRevokedAt() == null) {
            session.setRevokedAt(clock.instant());
            session.setRevocationReason("SESSION_REVOKED");
            sessionRepository.save(session);

            auditRecorder.record(
                    principal.tenantId(),
                    principal.userId(),
                    "SESSION_REVOKED",
                    "AUTH_SESSION",
                    session.getId().toString(),
                    null,
                    Map.of("revokedBySessionId", principal.sessionId().toString())
            );
        }
    }

    @Transactional
    public GenericMessageResponse requestPasswordReset(String email, String clientIp) {
        String normalizedEmail = normalizeEmail(email);
        int window = authProperties.rateLimit().windowSeconds();
        rateLimiterService.checkAndRecord("reset:ip:" + normalizeIp(clientIp),
                authProperties.rateLimit().resetRequestMaxAttempts(), window);
        rateLimiterService.checkAndRecord("reset:email:" + normalizedEmail,
                authProperties.rateLimit().resetRequestMaxAttempts(), window);

        // Identical generic response regardless of account existence or status (anti-enumeration)
        userRepository.findByEmailIgnoreCase(normalizedEmail).ifPresent(user -> {
            if (user.getStatus() != UserStatus.ACTIVE) {
                return;
            }
            membershipRepository.findByUserIdAndStatus(user.getId(), MembershipStatus.ACTIVE).stream()
                    .findFirst()
                    .flatMap(m -> tenantService.findSummary(m.getTenantId()))
                    .ifPresent(tenant -> {
                        if (tenant.status() == TenantStatus.SUSPENDED) {
                            return;
                        }
                        issueAuthToken(
                                user.getId(),
                                tenant.id(),
                                user.getEmail(),
                                tenant.code(),
                                AuthTokenType.PASSWORD_RESET,
                                clock.instant().plus(authProperties.passwordResetTokenTtlMinutes(), ChronoUnit.MINUTES)
                        );
                        auditRecorder.record(
                                tenant.id(),
                                user.getId(),
                                "PASSWORD_RESET_REQUESTED",
                                "USER",
                                user.getId().toString(),
                                null,
                                Map.of("email", user.getEmail())
                        );
                    });
        });

        return new GenericMessageResponse(GENERIC_RESET_MESSAGE);
    }

    @Transactional
    public GenericMessageResponse confirmPasswordReset(String rawToken, String newPassword, String clientIp) {
        rateLimiterService.checkAndRecord(
                "reset-confirm:ip:" + normalizeIp(clientIp),
                authProperties.rateLimit().tokenVerifyMaxAttempts(),
                authProperties.rateLimit().windowSeconds()
        );
        validatePasswordStrength(newPassword);

        Instant now = clock.instant();
        String hash = TokenHashUtil.sha256Hex(rawToken.trim());
        AuthToken token = tokenRepository.findByTokenHashAndTokenType(hash, AuthTokenType.PASSWORD_RESET)
                .orElseThrow(() -> new ApiException(
                        ErrorCode.VALIDATION_ERROR,
                        "Password reset token is invalid or has expired."
                ));

        if (token.getConsumedAt() != null || !token.getExpiresAt().isAfter(now)) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Password reset token is invalid or has expired.");
        }

        User user = userRepository.findById(token.getUserId())
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "User account not found."));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Password cannot be reset for an inactive or disabled account.");
        }

        user.setPasswordHash(passwordEncoder.encode(newPassword));
        userRepository.save(user);

        token.setConsumedAt(now);
        tokenRepository.save(token);

        List<AuthSession> activeSessions = sessionRepository.findByUserIdAndRevokedAtIsNull(user.getId());
        for (AuthSession session : activeSessions) {
            session.setRevokedAt(now);
            session.setRevocationReason("PASSWORD_RESET");
        }
        sessionRepository.saveAll(activeSessions);

        UUID tenantId = resolveTenantIdForToken(token, user.getId());
        auditRecorder.record(
                tenantId,
                user.getId(),
                "PASSWORD_RESET_COMPLETED",
                "USER",
                user.getId().toString(),
                null,
                Map.of("revokedSessions", activeSessions.size())
        );

        return new GenericMessageResponse("Password has been reset successfully. Please sign in with your new password.");
    }

    @Transactional(readOnly = true)
    public MeResponse getCurrentUser(AuthenticatedPrincipal principal) {
        User user = userRepository.findById(principal.userId())
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "User not found."));
        TenantProfileDto centre = tenantService.getCurrentCentre();
        return new MeResponse(
                new UserSummaryDto(
                        user.getId(),
                        user.getEmail(),
                        user.getFullName(),
                        user.getPhone(),
                        user.getStatus().name(),
                        user.isEmailVerified(),
                        principal.owner(),
                        principal.roles(),
                        principal.permissions(),
                        UserAuthorityResolver.resolveAvailableModes(principal.roles(), principal.permissions()),
                        user.getLastLoginAt()
                ),
                centre,
                principal.sessionId()
        );
    }

    private AuthSessionResponse buildSessionResponse(
            User user,
            TenantMembership membership,
            TenantProfileDto tenant,
            AuthSession session,
            String rawRefreshToken
    ) {
        JwtService.IssuedAccessToken accessToken = jwtService.issueAccessToken(
                user.getId(),
                session.getId(),
                tenant.id(),
                tenant.code(),
                user.getEmail()
        );
        UserAuthorityResolver.RolePermissionBundle bundle =
                authorityResolver.loadRolesAndPermissions(tenant.id(), user.getId());

        return new AuthSessionResponse(
                accessToken.token(),
                rawRefreshToken,
                "Bearer",
                accessToken.expiresInSeconds(),
                accessToken.expiresAt(),
                session.getId(),
                new UserSummaryDto(
                        user.getId(),
                        user.getEmail(),
                        user.getFullName(),
                        user.getPhone(),
                        user.getStatus().name(),
                        user.isEmailVerified(),
                        membership.isOwner(),
                        bundle.roles(),
                        bundle.permissions(),
                        UserAuthorityResolver.resolveAvailableModes(bundle.roles(), bundle.permissions()),
                        user.getLastLoginAt()
                ),
                tenant
        );
    }

    private TenantMembership resolveMembershipForLogin(UUID userId, String requestedTenantCode, String ip) {
        List<TenantMembership> allMemberships = membershipRepository.findByUserId(userId);
        List<TenantMembership> activeMemberships = allMemberships.stream()
                .filter(m -> m.getStatus() == MembershipStatus.ACTIVE)
                .toList();

        if (StringUtils.hasText(requestedTenantCode)) {
            TenantProfileDto requestedTenant = tenantService.findByCode(requestedTenantCode)
                    .orElseThrow(() -> {
                        recordFailedLoginAudit(userId, "TENANT_ACCESS_DENIED", ip);
                        return new ApiException(ErrorCode.FORBIDDEN, "You do not have active access to that centre.");
                    });
            return activeMemberships.stream()
                    .filter(m -> m.getTenantId().equals(requestedTenant.id()))
                    .findFirst()
                    .orElseThrow(() -> {
                        recordFailedLoginAudit(userId, "MEMBERSHIP_INACTIVE_OR_MISSING", ip);
                        return new ApiException(ErrorCode.FORBIDDEN, "You do not have active access to that centre.");
                    });
        }

        if (activeMemberships.isEmpty()) {
            recordFailedLoginAudit(userId, "MEMBERSHIP_SUSPENDED_OR_REVOKED", ip);
            throw new ApiException(
                    ErrorCode.FORBIDDEN,
                    "Your tuition centre membership is suspended or revoked."
            );
        }

        if (activeMemberships.size() > 1) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "Multiple centre workspaces found for this account. Please provide your centre code to sign in."
            );
        }

        return activeMemberships.getFirst();
    }

    private String issueAuthToken(
            UUID userId,
            UUID tenantId,
            String email,
            String tenantCode,
            AuthTokenType tokenType,
            Instant expiresAt
    ) {
        Instant now = clock.instant();
        List<AuthToken> previousTokens = tokenRepository.findByUserIdAndTokenTypeAndConsumedAtIsNull(userId, tokenType);
        for (AuthToken prev : previousTokens) {
            prev.setConsumedAt(now);
        }
        tokenRepository.saveAll(previousTokens);

        String rawToken = TokenHashUtil.generateOpaqueToken();
        AuthToken token = new AuthToken();
        token.setUserId(userId);
        token.setTenantId(tenantId);
        token.setTokenType(tokenType);
        token.setTokenHash(TokenHashUtil.sha256Hex(rawToken));
        token.setExpiresAt(expiresAt);
        tokenRepository.save(token);

        tokenDeliveryService.dispatchToken(tenantId, userId, email, tenantCode, tokenType, rawToken, expiresAt);
        return rawToken;
    }

    private UUID resolveTenantIdForToken(AuthToken token, UUID userId) {
        if (token.getTenantId() != null) {
            return token.getTenantId();
        }
        return membershipRepository.findByUserId(userId).stream()
                .findFirst()
                .map(TenantMembership::getTenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "No tenant workspace associated."));
    }

    private void recordFailedLoginAudit(UUID userId, String reason, String ip) {
        membershipRepository.findByUserId(userId).stream()
                .findFirst()
                .ifPresent(membership -> {
                    Map<String, Object> metadata = new LinkedHashMap<>();
                    metadata.put("reason", reason);
                    metadata.put("ipAddress", ip);
                    auditRecorder.recordInNewTransaction(
                            membership.getTenantId(),
                            userId,
                            "LOGIN_FAILED",
                            "AUTH_SESSION",
                            userId.toString(),
                            null,
                            metadata
                    );
                });
    }

    private void validatePasswordStrength(String password) {
        if (!StringUtils.hasText(password)
                || password.length() < 8
                || password.length() > 128
                || !password.chars().anyMatch(Character::isLetter)
                || !password.chars().anyMatch(Character::isDigit)) {
            throw new ApiException(
                    ErrorCode.VALIDATION_ERROR,
                    "One or more request fields failed validation.",
                    null,
                    List.of(new GlobalExceptionHandler.FieldViolation(
                            "password",
                            "Password must be 8-128 characters and include at least one letter and one digit."
                    ))
            );
        }
    }

    private static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    private static String normalizeIp(String ip) {
        return StringUtils.hasText(ip) ? ip.trim() : "unknown";
    }

    private static String truncate(String value, int maxLen) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLen ? value : value.substring(0, maxLen);
    }

    public record RegisterCentreCommand(
            String centreName,
            String centreCode,
            String ownerFullName,
            String email,
            String phone,
            String address,
            String password,
            String timezone,
            String currencyCode
    ) {
    }

    public record LoginCommand(String email, String password, String tenantCode) {
    }

    public record CentreRegistrationResponse(
            UUID tenantId,
            String tenantCode,
            String centreName,
            String timezone,
            UUID ownerUserId,
            String email,
            String accountStatus,
            boolean activationRequired,
            String devActivationToken
    ) {
    }

    public record AccountActivationResponse(
            boolean activated,
            String email,
            String tenantCode,
            String centreName
    ) {
    }

    public record GenericMessageResponse(String message) {
    }

    public record UserSummaryDto(
            UUID id,
            String email,
            String fullName,
            String phone,
            String status,
            boolean emailVerified,
            boolean owner,
            Set<String> roles,
            Set<String> permissions,
            List<String> availableModes,
            Instant lastLoginAt
    ) {
    }

    public record AuthSessionResponse(
            String accessToken,
            String refreshToken,
            String tokenType,
            long expiresInSeconds,
            Instant accessTokenExpiresAt,
            UUID sessionId,
            UserSummaryDto user,
            TenantProfileDto centre
    ) {
    }

    public record ActiveSessionView(
            UUID id,
            String userAgent,
            String ipAddress,
            Instant createdAt,
            Instant lastUsedAt,
            Instant expiresAt,
            boolean current
    ) {
    }

    public record MeResponse(
            UserSummaryDto user,
            TenantProfileDto centre,
            UUID sessionId
    ) {
    }
}
