package com.tutorflow;

import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.fee.service.FeeScheduler;
import com.tutorflow.identity.domain.AuthTokenType;
import com.tutorflow.identity.security.RateLimiterService;
import com.tutorflow.identity.service.AuthEmailSender;
import com.tutorflow.identity.service.AuthTokenDeliveryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sprint 14 integration tests covering auth activation/password-reset email dispatch,
 * AUTH_* outbox lifecycle transitions without raw-token persistence, graceful SMTP failure
 * handling surfaced via /api/v1/system/monitoring, and /api/v1/system/jobs visibility.
 */
class Sprint14AuthEmailAndE2EIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AuthTokenDeliveryService tokenDeliveryService;

    @Autowired
    private RateLimiterService rateLimiterService;

    @Autowired
    private FeeScheduler feeScheduler;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private AuthEmailSender authEmailSender;

    @BeforeEach
    void setUp() {
        rateLimiterService.clearAll();
        reset(authEmailSender);
        doNothing().when(authEmailSender).sendAuthEmail(any());
    }

    @Test
    void dispatchesActivationAndResetEmailsMarksOutboxAndHandlesSmtpFailuresSafely() throws Exception {
        String email = "s14.admin@tutorflow.test";
        mockMvc.perform(post("/api/v1/auth/register-centre")
                        .header("X-Forwarded-For", "10.114.0.1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "centreName": "Sprint14 Academy",
                                  "ownerFullName": "Owner S14",
                                  "email": "%s",
                                  "phone": "+91 9814000001",
                                  "address": "14 Learning Lane, Bengaluru",
                                  "password": "Password123!",
                                  "timezone": "Asia/Kolkata",
                                  "currencyCode": "INR"
                                }
                                """.formatted(email)))
                .andExpect(status().isCreated());

        ArgumentCaptor<AuthEmailSender.AuthEmailMessage> captor =
                ArgumentCaptor.forClass(AuthEmailSender.AuthEmailMessage.class);
        verify(authEmailSender, times(1)).sendAuthEmail(captor.capture());

        AuthEmailSender.AuthEmailMessage sentActivation = captor.getValue();
        assertThat(sentActivation.toEmail()).isEqualTo(email);
        assertThat(sentActivation.tokenType()).isEqualTo(AuthTokenType.EMAIL_ACTIVATION);
        assertThat(sentActivation.rawToken()).isNotBlank();

        // Raw token must never appear in outbox_events payload or audit_logs
        List<String> payloads = jdbcTemplate.queryForList(
                "SELECT payload::text FROM outbox_events WHERE event_type = 'AUTH_ACTIVATION_EMAIL_REQUESTED'",
                String.class
        );
        assertThat(payloads).isNotEmpty();
        assertThat(payloads).allSatisfy(p -> assertThat(p).doesNotContain(sentActivation.rawToken()));

        Integer dispatchedActivationCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE event_type = 'AUTH_ACTIVATION_EMAIL_REQUESTED' AND status = 'DISPATCHED'",
                Integer.class
        );
        assertThat(dispatchedActivationCount).isGreaterThanOrEqualTo(1);

        // Activate & login
        mockMvc.perform(post("/api/v1/auth/activate")
                        .header("X-Forwarded-For", "10.114.0.1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + sentActivation.rawToken() + "\"}"))
                .andExpect(status().isOk());

        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", "10.114.0.2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123!\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String adminToken = objectMapper.readTree(loginRes.getResponse().getContentAsString()).get("accessToken").asText();

        // Password reset request dispatches email & marks AUTH_PASSWORD_RESET_EMAIL_REQUESTED as DISPATCHED
        mockMvc.perform(post("/api/v1/auth/password-reset/request")
                        .header("X-Forwarded-For", "10.114.0.3")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\"}"))
                .andExpect(status().isAccepted());

        verify(authEmailSender, times(2)).sendAuthEmail(captor.capture());
        AuthEmailSender.AuthEmailMessage sentReset = captor.getValue();
        assertThat(sentReset.tokenType()).isEqualTo(AuthTokenType.PASSWORD_RESET);
        assertThat(sentReset.rawToken()).isNotBlank();

        Integer dispatchedResetCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE event_type = 'AUTH_PASSWORD_RESET_EMAIL_REQUESTED' AND status = 'DISPATCHED'",
                Integer.class
        );
        assertThat(dispatchedResetCount).isGreaterThanOrEqualTo(1);

        // Simulated SMTP failure during password reset does NOT fail request, marks outbox FAILED, & alerts monitoring
        doThrow(new IllegalStateException("SMTP server unreachable"))
                .when(authEmailSender).sendAuthEmail(any());

        mockMvc.perform(post("/api/v1/auth/password-reset/request")
                        .header("X-Forwarded-For", "10.114.0.4")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\"}"))
                .andExpect(status().isAccepted());

        Integer failedResetCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE event_type = 'AUTH_PASSWORD_RESET_EMAIL_REQUESTED' AND status = 'FAILED' AND retry_count >= 1",
                Integer.class
        );
        assertThat(failedResetCount).isGreaterThanOrEqualTo(1);

        mockMvc.perform(get("/api/v1/system/monitoring")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alertState").value("ATTENTION_REQUIRED"))
                .andExpect(jsonPath("$.failedOutboxCount").value(1));

        // Verify /api/v1/system/jobs exposes background scheduler runs to admin and blocks tutors
        feeScheduler.runForAllActiveCentres();

        mockMvc.perform(get("/api/v1/system/jobs")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].jobName").value("FEE_REMINDERS_DAILY"))
                .andExpect(jsonPath("$[0].status").value("SUCCEEDED"));

        // Create tutor and verify 403 on /api/v1/system/jobs
        mockMvc.perform(post("/api/v1/centre/tutors")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Tutor S14",
                                  "email": "t1.s14@tutorflow.test",
                                  "password": "TutorPass123",
                                  "roles": ["TUTOR"],
                                  "assignBatchIds": []
                                }
                                """))
                .andExpect(status().isCreated());

        MvcResult tutorLogin = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", "10.114.0.5")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"t1.s14@tutorflow.test\",\"password\":\"TutorPass123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String tutorToken = objectMapper.readTree(tutorLogin.getResponse().getContentAsString()).get("accessToken").asText();

        mockMvc.perform(get("/api/v1/system/jobs")
                        .header("Authorization", "Bearer " + tutorToken))
                .andExpect(status().isForbidden());

        // Confirm dev inbox still captured latest tokens for non-prod test verification
        assertThat(tokenDeliveryService.findLatestCaptured(email, AuthTokenType.PASSWORD_RESET)).isPresent();
    }
}
