package com.tutorflow;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.common.config.TutorFlowProperties;
import com.tutorflow.identity.domain.AuthTokenType;
import com.tutorflow.identity.domain.User;
import com.tutorflow.identity.repository.AuthTokenRepository;
import com.tutorflow.identity.repository.UserRepository;
import com.tutorflow.identity.security.RateLimiterService;
import com.tutorflow.identity.service.AuthTokenDeliveryService;
import com.tutorflow.tenant.domain.TenantStatus;
import com.tutorflow.tenant.service.TenantService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Comprehensive Sprint 1 integration test suite verifying:
 * multi-centre registration, activation, login/logout, session refresh rotation,
 * concurrent sessions, password reset anti-enumeration, rate limiting, disabled users,
 * suspended tenants, last-admin safeguard, and strict tenant isolation.
 */
class Sprint1AuthAndTenantIsolationIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AuthTokenDeliveryService tokenDeliveryService;

    @Autowired
    private AuthTokenRepository authTokenRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TenantService tenantService;

    @Autowired
    private RateLimiterService rateLimiterService;

    @Autowired
    private TutorFlowProperties properties;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void resetRateLimiter() {
        rateLimiterService.clearAll();
    }

    @Test
    void registersMultipleCentresActivatesIsolatesTenantsAndEnforcesCrossTenantBoundaries() throws Exception {
        // 1. Register Centre A and Centre B
        CentreFixture centreA = registerAndActivateCentre(
                "Alpha Coaching", "Owner Alpha", "alpha@coach.test", "+91 9811100001", "Asia/Kolkata", "SecretPass123"
        );
        CentreFixture centreB = registerAndActivateCentre(
                "Beta Academy", "Owner Beta", "beta@academy.test", "+91 9822200002", "UTC", "SecretPass123"
        );

        assertThat(centreA.tenantId()).isNotEqualTo(centreB.tenantId());
        assertThat(centreA.tenantCode()).isNotEqualTo(centreB.tenantCode());

        // 2. Duplicate email & accidental duplicate centre registration rejected (409)
        mockMvc.perform(post("/api/v1/auth/register-centre")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registrationJson("Different Name", "Other Owner", "ALPHA@coach.test", "+91 9899999999", "UTC", "SecretPass123")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CONFLICT"));

        mockMvc.perform(post("/api/v1/auth/register-centre")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registrationJson("  alpha   coaching ", "Clone Owner", "alpha.clone@coach.test", "+919811100001", "Asia/Kolkata", "SecretPass123")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CONFLICT"));

        // 3. Login to Centre A & Centre B
        LoginSession sessionA = login(centreA.email(), "SecretPass123", "10.10.1.1");
        LoginSession sessionB = login(centreB.email(), "SecretPass123", "10.10.1.2");

        // 4. Centre A accesses own workspace only
        mockMvc.perform(get("/api/v1/centre")
                        .header("Authorization", "Bearer " + sessionA.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(centreA.tenantId().toString()))
                .andExpect(jsonPath("$.name").value("Alpha Coaching"))
                .andExpect(jsonPath("$.timezone").value("Asia/Kolkata"));

        // 5. Spoofed X-Tenant-Id header or query parameter pointing to Centre B is rejected (403)
        mockMvc.perform(get("/api/v1/centre")
                        .header("Authorization", "Bearer " + sessionA.accessToken())
                        .header("X-Tenant-Id", centreB.tenantId().toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("FORBIDDEN"));

        mockMvc.perform(get("/api/v1/centre")
                        .queryParam("tenantId", centreB.tenantId().toString())
                        .header("Authorization", "Bearer " + sessionA.accessToken()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("FORBIDDEN"));

        // 6. Centre A updates its own profile -> Centre B remains untouched
        mockMvc.perform(patch("/api/v1/centre")
                        .header("Authorization", "Bearer " + sessionA.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "name": "Alpha Coaching Pro", "currencyCode": "USD" }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Alpha Coaching Pro"))
                .andExpect(jsonPath("$.currencyCode").value("USD"));

        mockMvc.perform(get("/api/v1/centre")
                        .header("Authorization", "Bearer " + sessionB.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Beta Academy"))
                .andExpect(jsonPath("$.currencyCode").value("INR"));

        // 7. Centre A cannot revoke Centre B's session ID or alter Centre B's owner status (404, zero leak)
        mockMvc.perform(delete("/api/v1/auth/sessions/" + sessionB.sessionId())
                        .header("Authorization", "Bearer " + sessionA.accessToken()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));

        mockMvc.perform(patch("/api/v1/centre/members/" + centreB.ownerUserId() + "/status")
                        .header("Authorization", "Bearer " + sessionA.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "userStatus": "DISABLED" }
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));

        // 8. Centre A audit logs contain only Centre A actions (never Centre B's)
        MvcResult auditResult = mockMvc.perform(get("/api/v1/centre/audit-logs")
                        .header("Authorization", "Bearer " + sessionA.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray())
                .andReturn();
        String auditBody = auditResult.getResponse().getContentAsString();
        assertThat(auditBody).contains("CENTRE_REGISTERED", "ACCOUNT_ACTIVATED", "LOGIN_SUCCEEDED", "CENTRE_PROFILE_UPDATED");
        assertThat(auditBody).doesNotContain("Beta Academy");
    }

    @Test
    void enforcesActivationRefreshRotationLogoutConcurrentSessionsAndExpiredTokens() throws Exception {
        String email = "session.owner@tutorflow.test";
        MvcResult regRes = mockMvc.perform(post("/api/v1/auth/register-centre")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registrationJson("Session Lab", "Session Owner", email, "+91 9833300003", "Asia/Kolkata", "SecretPass123")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.activationRequired").value(true))
                // expose-dev-tokens is false in test profile -> never leak raw token in HTTP payload
                .andExpect(jsonPath("$.devActivationToken").doesNotExist())
                .andReturn();

        JsonNode regJson = objectMapper.readTree(regRes.getResponse().getContentAsString());
        UUID ownerId = UUID.fromString(regJson.get("ownerUserId").asText());

        // Login before activation rejected
        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", "10.20.1.1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(email, "SecretPass123")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("FORBIDDEN"));

        // Invalid activation token rejected
        mockMvc.perform(post("/api/v1/auth/activate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "token": "nonexistent-activation-token" }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

        // Activate using captured notification token
        String rawActivation = tokenDeliveryService
                .findLatestCaptured(email, AuthTokenType.EMAIL_ACTIVATION)
                .orElseThrow()
                .rawToken();

        mockMvc.perform(post("/api/v1/auth/activate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + rawActivation + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activated").value(true));

        // Reusing single-use activation token fails
        mockMvc.perform(post("/api/v1/auth/activate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + rawActivation + "\"}"))
                .andExpect(status().isBadRequest());

        // Concurrent sessions: Session 1 and Session 2
        LoginSession s1 = login(email, "SecretPass123", "10.20.1.2");
        LoginSession s2 = login(email, "SecretPass123", "10.20.1.3");

        mockMvc.perform(get("/api/v1/auth/sessions")
                        .header("Authorization", "Bearer " + s1.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        // Refresh rotation on Session 1
        MvcResult refreshRes = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + s1.refreshToken() + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode refreshedJson = objectMapper.readTree(refreshRes.getResponse().getContentAsString());
        String s1RotatedAccess = refreshedJson.get("accessToken").asText();
        String s1RotatedRefresh = refreshedJson.get("refreshToken").asText();
        assertThat(s1RotatedRefresh).isNotEqualTo(s1.refreshToken());

        // Logout Session 1 -> immediately invalidates Session 1 access token, while Session 2 remains active
        mockMvc.perform(post("/api/v1/auth/logout")
                        .header("Authorization", "Bearer " + s1RotatedAccess))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + s1RotatedAccess))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + s2.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.id").value(ownerId.toString()));

        // Replay of already-rotated refresh token rejected & Session 2 remains intact
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + s1.refreshToken() + "\"}"))
                .andExpect(status().isUnauthorized());

        // Expired JWT rejected with 401
        String expiredJwt = buildExpiredJwt(ownerId, s2.sessionId(), UUID.fromString(regJson.get("tenantId").asText()),
                regJson.get("tenantCode").asText(), email);
        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + expiredJwt))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));

        // Logout-all revokes Session 2 too
        mockMvc.perform(post("/api/v1/auth/logout-all")
                        .header("Authorization", "Bearer " + s2.accessToken()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + s2.accessToken()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void enforcesPasswordResetAntiEnumerationLastAdminProtectionDisabledUserSuspendedTenantAndRateLimit()
            throws Exception {
        CentreFixture centre = registerAndActivateCentre(
                "Guardrail Academy", "Guardrail Owner", "guardrail@tutorflow.test", "+91 9844400004", "Asia/Kolkata", "SecretPass123"
        );

        // 1. Password reset anti-enumeration: identical 202 response for known vs unknown emails
        MvcResult knownReset = mockMvc.perform(post("/api/v1/auth/password-reset/request")
                        .header("X-Forwarded-For", "10.30.1.1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + centre.email() + "\"}"))
                .andExpect(status().isAccepted())
                .andReturn();

        MvcResult unknownReset = mockMvc.perform(post("/api/v1/auth/password-reset/request")
                        .header("X-Forwarded-For", "10.30.1.2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"nonexistent.user@tutorflow.test\"}"))
                .andExpect(status().isAccepted())
                .andReturn();

        assertThat(knownReset.getResponse().getContentAsString())
                .isEqualTo(unknownReset.getResponse().getContentAsString());

        // Login before password reset creates an active session
        LoginSession preResetSession = login(centre.email(), "SecretPass123", "10.30.1.3");

        // Confirm password reset -> updates password, consumes token, revokes active sessions
        String resetToken = tokenDeliveryService
                .findLatestCaptured(centre.email(), AuthTokenType.PASSWORD_RESET)
                .orElseThrow()
                .rawToken();

        mockMvc.perform(post("/api/v1/auth/password-reset/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + resetToken + "\",\"newPassword\":\"NewStrongPass456\"}"))
                .andExpect(status().isOk());

        // Old session revoked immediately after password reset
        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + preResetSession.accessToken()))
                .andExpect(status().isUnauthorized());

        // Old password fails, new password succeeds
        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", "10.30.1.4")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(centre.email(), "SecretPass123")))
                .andExpect(status().isUnauthorized());

        LoginSession postResetSession = login(centre.email(), "NewStrongPass456", "10.30.1.5");

        // 2. Last active owner/admin cannot disable themselves (409 Conflict)
        mockMvc.perform(patch("/api/v1/centre/members/" + centre.ownerUserId() + "/status")
                        .header("Authorization", "Bearer " + postResetSession.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "userStatus": "DISABLED" }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CONFLICT"));

        // 3. Failed login audit event persisted in independent transaction + basic rate limiting (429)
        String rateLimitEmail = "ratelimit@tutorflow.test";
        registerAndActivateCentre(
                "Rate Limit Academy", "Rate Owner", rateLimitEmail, "+91 9855500005", "UTC", "SecretPass123"
        );

        for (int attempt = 0; attempt < 5; attempt++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .header("X-Forwarded-For", "10.30.1.10")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(loginJson(rateLimitEmail, "WrongPass999")))
                    .andExpect(status().isUnauthorized());
        }

        // 6th attempt blocked with 429 + Retry-After header
        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", "10.30.1.10")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(rateLimitEmail, "WrongPass999")))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"));

        Integer failedLogins = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_logs WHERE action = 'LOGIN_FAILED' AND actor_user_id = (SELECT id FROM users WHERE LOWER(email) = ?)",
                Integer.class,
                rateLimitEmail
        );
        assertThat(failedLogins).isEqualTo(5);

        // 4. Suspended tenant blocks active token AND login immediately
        tenantService.updateTenantStatus(centre.tenantId(), TenantStatus.SUSPENDED, centre.ownerUserId(), "Compliance hold");
        mockMvc.perform(get("/api/v1/centre")
                        .header("Authorization", "Bearer " + postResetSession.accessToken()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("FORBIDDEN"));

        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", "10.30.1.11")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(centre.email(), "NewStrongPass456")))
                .andExpect(status().isForbidden());

        // Reactivate tenant, then test disabled user
        tenantService.updateTenantStatus(centre.tenantId(), TenantStatus.ACTIVE, centre.ownerUserId(), "Restored");
        User owner = userRepository.findById(centre.ownerUserId()).orElseThrow();
        owner.setStatus(com.tutorflow.identity.domain.UserStatus.DISABLED);
        userRepository.save(owner);

        mockMvc.perform(get("/api/v1/centre")
                        .header("Authorization", "Bearer " + postResetSession.accessToken()))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", "10.30.1.12")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(centre.email(), "NewStrongPass456")))
                .andExpect(status().isForbidden());

        // Expired password reset token rejected
        String expiredResetReq = "{\"email\":\"" + rateLimitEmail + "\"}";
        mockMvc.perform(post("/api/v1/auth/password-reset/request")
                        .header("X-Forwarded-For", "10.30.1.13")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(expiredResetReq))
                .andExpect(status().isAccepted());

        String expiredResetToken = tokenDeliveryService
                .findLatestCaptured(rateLimitEmail, AuthTokenType.PASSWORD_RESET)
                .orElseThrow()
                .rawToken();
        jdbcTemplate.update("UPDATE auth_tokens SET expires_at = NOW() - INTERVAL '1 hour' WHERE user_id = (SELECT id FROM users WHERE LOWER(email) = ?)", rateLimitEmail);

        mockMvc.perform(post("/api/v1/auth/password-reset/confirm")
                        .header("X-Forwarded-For", "10.30.1.14")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + expiredResetToken + "\",\"newPassword\":\"AnotherPass789\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

        // Wrong password on disabled user returns generic 401 (no account status leak)
        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", "10.30.1.15")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(centre.email(), "WrongPassword123")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));

        // Resend activation anti-enumeration
        MvcResult resendKnown = mockMvc.perform(post("/api/v1/auth/activate/resend")
                        .header("X-Forwarded-For", "10.30.1.16")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + centre.email() + "\"}"))
                .andExpect(status().isAccepted())
                .andReturn();
        MvcResult resendUnknown = mockMvc.perform(post("/api/v1/auth/activate/resend")
                        .header("X-Forwarded-For", "10.30.1.17")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"nobody@tutorflow.test\"}"))
                .andExpect(status().isAccepted())
                .andReturn();
        assertThat(resendKnown.getResponse().getContentAsString())
                .isEqualTo(resendUnknown.getResponse().getContentAsString());

        assertThat(authTokenRepository.count()).isGreaterThan(0);
    }

    private CentreFixture registerAndActivateCentre(
            String centreName,
            String ownerName,
            String email,
            String phone,
            String timezone,
            String password
    ) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/register-centre")
                        .header("X-Forwarded-For", "10.99." + Math.abs(email.hashCode() % 200) + ".1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registrationJson(centreName, ownerName, email, phone, timezone, password)))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        String rawToken = tokenDeliveryService
                .findLatestCaptured(email, AuthTokenType.EMAIL_ACTIVATION)
                .orElseThrow()
                .rawToken();

        mockMvc.perform(post("/api/v1/auth/activate")
                        .header("X-Forwarded-For", "10.99." + Math.abs(email.hashCode() % 200) + ".2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + rawToken + "\"}"))
                .andExpect(status().isOk());

        return new CentreFixture(
                UUID.fromString(json.get("tenantId").asText()),
                json.get("tenantCode").asText(),
                UUID.fromString(json.get("ownerUserId").asText()),
                email
        );
    }

    private LoginSession login(String email, String password, String ip) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", ip)
                        .header("User-Agent", "Sprint1IntegrationTest/1.0")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(email, password)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        return new LoginSession(
                json.get("accessToken").asText(),
                json.get("refreshToken").asText(),
                UUID.fromString(json.get("sessionId").asText())
        );
    }

    private String buildExpiredJwt(UUID userId, UUID sessionId, UUID tenantId, String tenantCode, String email)
            throws Exception {
        byte[] keyBytes = MessageDigest.getInstance("SHA-256")
                .digest(properties.security().jwtSecret().getBytes(StandardCharsets.UTF_8));
        Instant past = Instant.now().minusSeconds(120);
        return Jwts.builder()
                .subject(userId.toString())
                .id(sessionId.toString())
                .claim("tid", tenantId.toString())
                .claim("tcode", tenantCode)
                .claim("email", email)
                .issuedAt(Date.from(past.minusSeconds(1800)))
                .expiration(Date.from(past))
                .signWith(Keys.hmacShaKeyFor(keyBytes))
                .compact();
    }

    private static String registrationJson(
            String centreName,
            String ownerName,
            String email,
            String phone,
            String timezone,
            String password
    ) {
        return """
                {
                  "centreName": "%s",
                  "ownerFullName": "%s",
                  "email": "%s",
                  "phone": "%s",
                  "address": "100 Education Street, Bengaluru",
                  "password": "%s",
                  "timezone": "%s",
                  "currencyCode": "INR"
                }
                """.formatted(centreName, ownerName, email, phone, password, timezone);
    }

    private static String loginJson(String email, String password) {
        return """
                {
                  "email": "%s",
                  "password": "%s"
                }
                """.formatted(email, password);
    }

    private record CentreFixture(UUID tenantId, String tenantCode, UUID ownerUserId, String email) {
    }

    private record LoginSession(String accessToken, String refreshToken, UUID sessionId) {
    }
}
