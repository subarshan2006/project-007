package com.tutorflow;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.identity.domain.AuthTokenType;
import com.tutorflow.identity.security.RateLimiterService;
import com.tutorflow.identity.service.AuthTokenDeliveryService;
import com.tutorflow.notification.service.NotificationWorkerService;
import com.tutorflow.notification.service.WhatsAppGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end Sprint 6 WhatsApp Automation integration test against PostgreSQL + Flyway V8:
 * centre whatsappEnabled toggle, non-blocking attendance finalize, guardian consent/preference/phone/fallback/sibling
 * resolution, approved template enforcement, transient 429/5xx exponential retries & exhaustion, invalid credentials,
 * outbox replay/crash idempotency, attendance Absent->Present queued alert cancellation, signed HMAC webhook delivery
 * progression + replay idempotency, RBAC, dashboard counts, Student Profile communications tab, and tenant isolation.
 */
class Sprint6WhatsAppAutomationIntegrationTest extends AbstractPostgresIntegrationTest {

    private static final String TEST_APP_SECRET = "test-whatsapp-webhook-secret-32-chars";
    private static final String TEST_VERIFY_TOKEN = "test-whatsapp-verify-token";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AuthTokenDeliveryService tokenDeliveryService;

    @Autowired
    private RateLimiterService rateLimiterService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private NotificationWorkerService workerService;

    @MockitoBean
    private WhatsAppGateway whatsAppGateway;

    @BeforeEach
    void setUp() {
        rateLimiterService.clearAll();
        reset(whatsAppGateway);
        AtomicInteger msgSeq = new AtomicInteger(1);
        when(whatsAppGateway.sendTemplate(any())).thenAnswer(invocation ->
                WhatsAppGateway.SendResult.accepted(200, "wamid.s6." + msgSeq.getAndIncrement())
        );
    }

    @Test
    void coversFullWhatsAppLifecycleGuardianRulesRetriesWebhooksRbacAndIsolation() throws Exception {
        String adminToken = registerActivateAndLogin(
                "Sprint6 Academy", "Owner S6", "s6.admin@tutorflow.test", "+91 9860000001"
        );
        String otherAdminToken = registerActivateAndLogin(
                "Sprint6 Other", "Other S6", "s6.other@tutorflow.test", "+91 9860000002"
        );

        UUID batchDisabled = createBatch(adminToken, "Disabled Batch S6", "Grade 11");
        UUID batchId = createBatch(adminToken, "Physics Core S6", "Grade 11");
        createTutorAccount(adminToken, "Tutor S6", "t1.s6@tutorflow.test", batchId);
        String tutorToken = login("t1.s6@tutorflow.test", "TutorPass123", "10.97.0.10");

        LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        String joined = today.minusDays(5).toString();

        // 1. Disabled-centre safeguard: finalizing absent succeeds without blocking; worker records CANCELLED WHATSAPP_DISABLED
        UUID sDisabled = createStudentWithInlineGuardian(
                adminToken, "Disabled Student", "S6-DIS", "Parent Dis", "+919861000000",
                true, "OPTED_IN", "en", true, true
        );
        enrollStudent(adminToken, batchDisabled, sDisabled, joined);
        UUID disabledSessionId = createOneOffSession(adminToken, batchDisabled, today.minusDays(2).toString(), "09:00", "10:00");
        finalizeSingleStudentAttendance(adminToken, disabledSessionId, sDisabled, "ABSENT");

        mockMvc.perform(post("/api/v1/notifications/dispatch-now")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outboxEventsProcessed").value(1));

        mockMvc.perform(get("/api/v1/notifications?studentId=" + sDisabled)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.whatsappEnabled").value(false))
                .andExpect(jsonPath("$.items[0].status").value("CANCELLED"))
                .andExpect(jsonPath("$.items[0].failureCode").value("WHATSAPP_DISABLED"));
        verify(whatsAppGateway, times(0)).sendTemplate(any());

        // Enable WhatsApp automation in Centre Settings
        mockMvc.perform(patch("/api/v1/centre")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"whatsappEnabled\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.whatsappEnabled").value(true));

        // 2. Non-blocking save even during gateway failure + Guardian edge cases & Siblings
        UUID s1 = createStudentWithInlineGuardian(
                adminToken, "Aarav S6", "S6-001", "Meena Parent", "+919861000001",
                true, "OPTED_IN", "en", true, true
        );
        // Fetch shared guardian ID and link to sibling S2 (shares same guardian)
        UUID sharedGuardianId = jdbcTemplate.queryForObject(
                "SELECT guardian_id FROM student_guardians WHERE student_id = ?",
                UUID.class, s1
        );
        UUID s2Sibling = createStudentWithExistingGuardian(adminToken, "Riya S6", "S6-002", sharedGuardianId);

        // S3: primary opted out, secondary eligible fallback
        UUID s3Fallback = createStudentWithFallbackGuardians(adminToken, "Kabir S6", "S6-003");

        // S4: primary NO_CONSENT -> later fixed & retried manually
        UUID s4NoConsent = createStudentWithInlineGuardian(
                adminToken, "NoConsent S6", "S6-004", "Neha S4", "+919861000004",
                true, "NOT_ASKED", "en", true, true
        );

        // S5: whatsappEnabled = false -> NO_WHATSAPP_ACCOUNT
        UUID s5NoWa = createStudentWithInlineGuardian(
                adminToken, "NoWA S6", "S6-005", "Vikram S5", "+919861000005",
                false, "OPTED_IN", "en", true, true
        );

        // S6: corrupted/invalid whatsapp_number in DB -> INVALID_PHONE
        UUID s6InvalidPhone = createStudentWithInlineGuardian(
                adminToken, "BadPhone S6", "S6-006", "Kiran S6", "+919861000006",
                true, "OPTED_IN", "en", true, true
        );
        jdbcTemplate.update(
                "UPDATE guardians SET whatsapp_number = '000-BAD' WHERE id = (SELECT guardian_id FROM student_guardians WHERE student_id = ?)",
                s6InvalidPhone
        );

        // S7: primary uses language 'hi' matching DRAFT Hindi template -> UNAPPROVED_TEMPLATE
        UUID s7DraftTpl = createStudentWithInlineGuardian(
                adminToken, "HindiTpl S6", "S6-007", "Sunita S7", "+919861000007",
                true, "OPTED_IN", "hi", true, true
        );
        String draftTemplateId = createTemplate(adminToken, "ABSENT_ALERT_HI", "Hindi Absent Alert", "absent_hi", "hi", "DRAFT");

        // S8: Absent corrected -> Present before worker runs
        UUID s8CorrectedBefore = createStudentWithInlineGuardian(
                adminToken, "FixBefore S6", "S6-008", "Raj S8", "+919861000008",
                true, "OPTED_IN", "en", true, true
        );

        for (UUID sid : new UUID[]{s1, s2Sibling, s3Fallback, s4NoConsent, s5NoWa, s6InvalidPhone, s7DraftTpl, s8CorrectedBefore}) {
            enrollStudent(adminToken, batchId, sid, joined);
        }

        UUID sessionId = createOneOffSession(adminToken, batchId, today.toString(), "16:00", "17:00");

        // Mark all 8 ABSENT and finalize while gateway throws exception (verifying attendance finalization never blocks!)
        when(whatsAppGateway.sendTemplate(any())).thenThrow(new RuntimeException("Simulated Cloud API offline"));
        String batchFinalizeJson = """
                {
                  "expectedVersion": 0,
                  "entries": [
                    { "studentId": "%s", "status": "ABSENT" },
                    { "studentId": "%s", "status": "ABSENT" },
                    { "studentId": "%s", "status": "ABSENT" },
                    { "studentId": "%s", "status": "ABSENT" },
                    { "studentId": "%s", "status": "ABSENT" },
                    { "studentId": "%s", "status": "ABSENT" },
                    { "studentId": "%s", "status": "ABSENT" },
                    { "studentId": "%s", "status": "ABSENT" }
                  ]
                }
                """.formatted(s1, s2Sibling, s3Fallback, s4NoConsent, s5NoWa, s6InvalidPhone, s7DraftTpl, s8CorrectedBefore);

        mockMvc.perform(post("/api/v1/attendance/sessions/" + sessionId + "/finalize")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batchFinalizeJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.finalized").value(true))
                .andExpect(jsonPath("$.absentOutboxEventsQueued").value(8));

        // Correct S8 ABSENT -> PRESENT BEFORE worker runs
        UUID s8AttRecordId = jdbcTemplate.queryForObject(
                "SELECT id FROM attendance_records WHERE class_session_id = ? AND student_id = ?",
                UUID.class, sessionId, s8CorrectedBefore
        );
        mockMvc.perform(post("/api/v1/attendance/records/" + s8AttRecordId + "/correct")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newStatus\":\"PRESENT\",\"reason\":\"Entered classroom late\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.record.status").value("PRESENT"));

        // Restore working mock returning deterministic wamids & trigger dispatch-now
        reset(whatsAppGateway);
        AtomicInteger wamidSeq = new AtomicInteger(100);
        when(whatsAppGateway.sendTemplate(any())).thenAnswer(invocation ->
                WhatsAppGateway.SendResult.accepted(200, "wamid.ok." + wamidSeq.getAndIncrement())
        );

        mockMvc.perform(post("/api/v1/notifications/dispatch-now")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notificationsCreated").value(7))
                .andExpect(jsonPath("$.sentCount").value(3))
                .andExpect(jsonPath("$.failedCount").value(0));

        mockMvc.perform(get("/api/v1/notifications")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.sent").value(3))
                .andExpect(jsonPath("$.counts.failed").value(4));

        // Verify sibling S1 & S2 both got SENT individually to +919861000001
        mockMvc.perform(get("/api/v1/notifications?studentId=" + s1)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].status").value("SENT"))
                .andExpect(jsonPath("$.items[0].recipientPhone").value("+919861000001"));
        mockMvc.perform(get("/api/v1/notifications?studentId=" + s2Sibling)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].status").value("SENT"))
                .andExpect(jsonPath("$.items[0].recipientPhone").value("+919861000001"));

        // Verify S3 fell back to secondary eligible guardian (+919861009999)
        mockMvc.perform(get("/api/v1/notifications?studentId=" + s3Fallback)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].status").value("SENT"))
                .andExpect(jsonPath("$.items[0].recipientPhone").value("+919861009999"));

        // Verify exact failure codes for S4, S5, S6, S7 and CANCELLED for S8
        assertStudentLatestNotificationStatus(adminToken, s4NoConsent, "FAILED", "NO_CONSENT");
        assertStudentLatestNotificationStatus(adminToken, s5NoWa, "FAILED", "NO_WHATSAPP_ACCOUNT");
        assertStudentLatestNotificationStatus(adminToken, s6InvalidPhone, "FAILED", "INVALID_PHONE");
        String s7NotifId = assertStudentLatestNotificationStatus(adminToken, s7DraftTpl, "FAILED", "UNAPPROVED_TEMPLATE");
        mockMvc.perform(get("/api/v1/notifications?studentId=" + s8CorrectedBefore)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));

        // 3. Approve Hindi template and manually retry S7 -> delivers SENT with attempts count updated
        mockMvc.perform(patch("/api/v1/notifications/templates/" + draftTemplateId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approvalStatus\":\"APPROVED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approvalStatus").value("APPROVED"));

        mockMvc.perform(post("/api/v1/notifications/" + s7NotifId + "/retry")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("QUEUED"));

        mockMvc.perform(post("/api/v1/notifications/dispatch-now")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sentCount").value(1));

        assertStudentLatestNotificationStatus(adminToken, s7DraftTpl, "SENT", null);

        // 4. Mid-batch crash recovery / duplicate outbox event idempotency: reset an outbox row back to PENDING
        UUID s1OutboxId = jdbcTemplate.queryForObject(
                "SELECT source_outbox_event_id FROM notifications WHERE student_id = ? LIMIT 1",
                UUID.class, s1
        );
        jdbcTemplate.update("UPDATE outbox_events SET status = 'PENDING' WHERE id = ?", s1OutboxId);
        mockMvc.perform(post("/api/v1/notifications/dispatch-now")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notificationsCreated").value(0));

        Long s1NotifCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE student_id = ?", Long.class, s1
        );
        assertThat(s1NotifCount).isEqualTo(1L);

        // 5. Transient 429 RATE_LIMITED backoff -> succeeds on 3rd attempt; 503 x3 -> RETRY_EXHAUSTED; 401 -> INVALID_CREDENTIALS
        UUID s9RateLimit = createStudentWithInlineGuardian(
                adminToken, "RetryS9", "S6-009", "Amit S9", "+919861000009",
                true, "OPTED_IN", "en", true, true
        );
        UUID s10Exhausted = createStudentWithInlineGuardian(
                adminToken, "ExhaustS10", "S6-010", "Pooja S10", "+919861000010",
                true, "OPTED_IN", "en", true, true
        );
        UUID s11BadCreds = createStudentWithInlineGuardian(
                adminToken, "CredS11", "S6-011", "Dev S11", "+919861000011",
                true, "OPTED_IN", "en", true, true
        );
        UUID s12CancelQueued = createStudentWithInlineGuardian(
                adminToken, "CancelQueued S12", "S6-012", "Ritu S12", "+919861000012",
                true, "OPTED_IN", "en", true, true
        );
        UUID batchRetry = createBatch(adminToken, "Retry Batch S6", "Grade 11");
        UUID batchExhaust = createBatch(adminToken, "Exhaust Batch S6", "Grade 11");
        UUID batchCred = createBatch(adminToken, "Cred Batch S6", "Grade 11");
        UUID batchCancel = createBatch(adminToken, "Cancel Batch S6", "Grade 11");

        enrollStudent(adminToken, batchRetry, s9RateLimit, joined);
        enrollStudent(adminToken, batchExhaust, s10Exhausted, joined);
        enrollStudent(adminToken, batchCred, s11BadCreds, joined);
        enrollStudent(adminToken, batchCancel, s12CancelQueued, joined);

        UUID retrySession = createOneOffSession(adminToken, batchRetry, today.minusDays(1).toString(), "11:00", "12:00");
        finalizeSingleStudentAttendance(adminToken, retrySession, s9RateLimit, "ABSENT");

        when(whatsAppGateway.sendTemplate(any()))
                .thenReturn(WhatsAppGateway.SendResult.transientFailure(429, "RATE_LIMITED", "Throttle", null))
                .thenReturn(WhatsAppGateway.SendResult.transientFailure(503, "PROVIDER_OUTAGE", "503", null))
                .thenReturn(WhatsAppGateway.SendResult.accepted(200, "wamid.retry.ok"));

        // Attempt 1 -> scheduled retry; Attempt 2 -> scheduled retry; Attempt 3 -> SENT!
        mockMvc.perform(post("/api/v1/notifications/dispatch-now").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scheduledRetryCount").value(1));
        mockMvc.perform(post("/api/v1/notifications/dispatch-now").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scheduledRetryCount").value(1));
        mockMvc.perform(post("/api/v1/notifications/dispatch-now").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sentCount").value(1));

        mockMvc.perform(get("/api/v1/notifications?studentId=" + s9RateLimit)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].status").value("SENT"))
                .andExpect(jsonPath("$.items[0].retryCount").value(2))
                .andExpect(jsonPath("$.items[0].attempts.length()").value(3));

        // Test RETRY_EXHAUSTED (3 consecutive 503s)
        UUID exhaustSession = createOneOffSession(adminToken, batchExhaust, today.minusDays(3).toString(), "11:00", "12:00");
        finalizeSingleStudentAttendance(adminToken, exhaustSession, s10Exhausted, "ABSENT");
        when(whatsAppGateway.sendTemplate(any()))
                .thenReturn(WhatsAppGateway.SendResult.transientFailure(503, "PROVIDER_OUTAGE", "Down", null));
        workerService.processAllPending();
        workerService.processAllPending();
        workerService.processAllPending();
        assertStudentLatestNotificationStatus(adminToken, s10Exhausted, "FAILED", "RETRY_EXHAUSTED");

        // Test INVALID_CREDENTIALS immediate fail (no retry)
        UUID credSession = createOneOffSession(adminToken, batchCred, today.minusDays(4).toString(), "11:00", "12:00");
        finalizeSingleStudentAttendance(adminToken, credSession, s11BadCreds, "ABSENT");
        when(whatsAppGateway.sendTemplate(any()))
                .thenReturn(WhatsAppGateway.SendResult.permanentFailure(401, "INVALID_CREDENTIALS", "Expired token"));
        mockMvc.perform(post("/api/v1/notifications/dispatch-now").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.failedCount").value(1))
                .andExpect(jsonPath("$.scheduledRetryCount").value(0));
        assertStudentLatestNotificationStatus(adminToken, s11BadCreds, "FAILED", "INVALID_CREDENTIALS");

        // Test QUEUED notification cancelled cleanly after Absent -> Present correction
        UUID cancelQueuedSession = createOneOffSession(adminToken, batchCancel, today.minusDays(5).toString(), "11:00", "12:00");
        finalizeSingleStudentAttendance(adminToken, cancelQueuedSession, s12CancelQueued, "ABSENT");
        when(whatsAppGateway.sendTemplate(any()))
                .thenReturn(WhatsAppGateway.SendResult.transientFailure(429, "RATE_LIMITED", "Try later", null));
        mockMvc.perform(post("/api/v1/notifications/dispatch-now").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scheduledRetryCount").value(1));
        assertStudentLatestNotificationStatus(adminToken, s12CancelQueued, "QUEUED", "RATE_LIMITED");

        UUID s12AttRecordId = jdbcTemplate.queryForObject(
                "SELECT id FROM attendance_records WHERE class_session_id = ? AND student_id = ?",
                UUID.class, cancelQueuedSession, s12CancelQueued
        );
        mockMvc.perform(post("/api/v1/attendance/records/" + s12AttRecordId + "/correct")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newStatus\":\"PRESENT\",\"reason\":\"Verified physically present\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/notifications/dispatch-now").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cancelledCount").value(1));
        assertStudentLatestNotificationStatus(adminToken, s12CancelQueued, "CANCELLED", "ATTENDANCE_CORRECTED");

        // 6. Webhook Verification Challenge, Constant-Time HMAC Validation, Status Progression & Idempotency
        mockMvc.perform(get("/api/v1/webhooks/whatsapp")
                        .param("hub.mode", "subscribe")
                        .param("hub.verify_token", "wrong-token")
                        .param("hub.challenge", "chal-1"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/webhooks/whatsapp")
                        .param("hub.mode", "subscribe")
                        .param("hub.verify_token", TEST_VERIFY_TOKEN)
                        .param("hub.challenge", "chal-999"))
                .andExpect(status().isOk())
                .andExpect(content().string("chal-999"));

        String s1Wamid = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/notifications?studentId=" + s1).header("Authorization", "Bearer " + adminToken))
                        .andReturn().getResponse().getContentAsString()
        ).get("items").get(0).get("providerMessageId").asText();

        String deliveredWebhookBody = webhookPayloadJson(s1Wamid, "delivered", "1765200001");
        mockMvc.perform(post("/api/v1/webhooks/whatsapp")
                        .header("X-Hub-Signature-256", "sha256=deadbeef")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(deliveredWebhookBody))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/webhooks/whatsapp")
                        .header("X-Hub-Signature-256", signHmac(deliveredWebhookBody))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(deliveredWebhookBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.appliedUpdates").value(1))
                .andExpect(jsonPath("$.duplicateSkipped").value(0));

        // Duplicate webhook delivery must skip idempotently
        mockMvc.perform(post("/api/v1/webhooks/whatsapp")
                        .header("X-Hub-Signature-256", signHmac(deliveredWebhookBody))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(deliveredWebhookBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.appliedUpdates").value(0))
                .andExpect(jsonPath("$.duplicateSkipped").value(1));

        // Read webhook -> READ
        String readWebhookBody = webhookPayloadJson(s1Wamid, "read", "1765200010");
        mockMvc.perform(post("/api/v1/webhooks/whatsapp")
                        .header("X-Hub-Signature-256", signHmac(readWebhookBody))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(readWebhookBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.appliedUpdates").value(1));

        // Out-of-order stale 'sent' webhook must NOT regress READ -> SENT
        String staleSentBody = webhookPayloadJson(s1Wamid, "sent", "1765200099");
        mockMvc.perform(post("/api/v1/webhooks/whatsapp")
                        .header("X-Hub-Signature-256", signHmac(staleSentBody))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(staleSentBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.appliedUpdates").value(0));

        assertStudentLatestNotificationStatus(adminToken, s1, "READ", null);

        // 7. RBAC, Live Student Profile Communications Tab, Admin Dashboard Hook & Tenant Isolation
        mockMvc.perform(get("/api/v1/notifications")
                        .header("Authorization", "Bearer " + tutorToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/students/" + s1 + "/profile")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.communications.sprintTarget").value("Sprint 6"))
                .andExpect(jsonPath("$.communications.notificationsCount").value(1))
                .andExpect(jsonPath("$.communications.messages.length()").value(1))
                .andExpect(jsonPath("$.communications.messages[0].status").value("READ"));

        mockMvc.perform(get("/api/v1/dashboard/admin")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hooks.notifications.ready").value(true));

        mockMvc.perform(get("/api/v1/notifications")
                        .header("Authorization", "Bearer " + otherAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));

        mockMvc.perform(post("/api/v1/notifications/" + s7NotifId + "/retry")
                        .header("Authorization", "Bearer " + otherAdminToken))
                .andExpect(status().isNotFound());
    }

    private String assertStudentLatestNotificationStatus(
            String token,
            UUID studentId,
            String expectedStatus,
            String expectedFailureCode
    ) throws Exception {
        MvcResult res = mockMvc.perform(get("/api/v1/notifications?studentId=" + studentId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].status").value(expectedStatus))
                .andReturn();
        JsonNode item = objectMapper.readTree(res.getResponse().getContentAsString()).get("items").get(0);
        if (expectedFailureCode != null) {
            assertThat(item.get("failureCode").asText()).isEqualTo(expectedFailureCode);
        }
        return item.get("id").asText();
    }

    private String createTemplate(
            String token,
            String code,
            String name,
            String providerName,
            String lang,
            String approvalStatus
    ) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/notifications/templates")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "%s",
                                  "name": "%s",
                                  "providerTemplateName": "%s",
                                  "languageCode": "%s",
                                  "eventType": "ATTENDANCE_ABSENT_FINALIZED",
                                  "bodyTemplate": "Namaste, {{1}} absent for {{2}} on {{3}} ({{4}}).",
                                  "approvalStatus": "%s",
                                  "active": true
                                }
                                """.formatted(code, name, providerName, lang, approvalStatus)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText();
    }

    private void finalizeSingleStudentAttendance(
            String token,
            UUID sessionId,
            UUID studentId,
            String attStatus
    ) throws Exception {
        mockMvc.perform(post("/api/v1/attendance/sessions/" + sessionId + "/finalize")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "expectedVersion": 0,
                                  "entries": [
                                    { "studentId": "%s", "status": "%s" }
                                  ]
                                }
                                """.formatted(studentId, attStatus)))
                .andExpect(status().isOk());
    }

    private UUID createStudentWithInlineGuardian(
            String token,
            String fullName,
            String admissionNo,
            String guardianName,
            String phone,
            boolean whatsappEnabled,
            String consentStatus,
            String lang,
            boolean primaryContact,
            boolean receivesNotifications
    ) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/students")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "%s",
                                  "admissionNumber": "%s",
                                  "grade": "Grade 11",
                                  "joiningDate": "2026-12-01",
                                  "guardians": [
                                    {
                                      "relationship": "MOTHER",
                                      "primaryContact": %s,
                                      "receivesNotifications": %s,
                                      "newGuardian": {
                                        "fullName": "%s",
                                        "primaryPhone": "%s",
                                        "whatsappEnabled": %s,
                                        "whatsappNumber": "%s",
                                        "consentStatus": "%s",
                                        "consentSource": "ADMISSION_FORM",
                                        "preferredLanguage": "%s"
                                      }
                                    }
                                  ]
                                }
                                """.formatted(
                                        fullName, admissionNo, primaryContact, receivesNotifications,
                                        guardianName, phone, whatsappEnabled, phone, consentStatus, lang
                                )))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID createStudentWithExistingGuardian(
            String token,
            String fullName,
            String admissionNo,
            UUID guardianId
    ) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/students")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "%s",
                                  "admissionNumber": "%s",
                                  "grade": "Grade 11",
                                  "joiningDate": "2026-12-01",
                                  "guardians": [
                                    {
                                      "existingGuardianId": "%s",
                                      "relationship": "MOTHER",
                                      "primaryContact": true,
                                      "receivesNotifications": true
                                    }
                                  ]
                                }
                                """.formatted(fullName, admissionNo, guardianId)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID createStudentWithFallbackGuardians(
            String token,
            String fullName,
            String admissionNo
    ) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/students")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "%s",
                                  "admissionNumber": "%s",
                                  "grade": "Grade 11",
                                  "joiningDate": "2026-12-01",
                                  "guardians": [
                                    {
                                      "relationship": "FATHER",
                                      "primaryContact": true,
                                      "receivesNotifications": true,
                                      "newGuardian": {
                                        "fullName": "Primary OptedOut",
                                        "primaryPhone": "+919861009998",
                                        "whatsappEnabled": true,
                                        "whatsappNumber": "+919861009998",
                                        "consentStatus": "WITHDRAWN",
                                        "preferredLanguage": "en"
                                      }
                                    },
                                    {
                                      "relationship": "MOTHER",
                                      "primaryContact": false,
                                      "receivesNotifications": true,
                                      "newGuardian": {
                                        "fullName": "Secondary Eligible",
                                        "primaryPhone": "+919861009999",
                                        "whatsappEnabled": true,
                                        "whatsappNumber": "+919861009999",
                                        "consentStatus": "OPTED_IN",
                                        "preferredLanguage": "en"
                                      }
                                    }
                                  ]
                                }
                                """.formatted(fullName, admissionNo)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID createBatch(String token, String name, String grade) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/batches")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"grade\":\"" + grade + "\",\"subjects\":[\"Physics\"]}"))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private void createTutorAccount(String token, String fullName, String email, UUID... assignBatches) throws Exception {
        StringBuilder batchJson = new StringBuilder("[");
        for (int i = 0; i < assignBatches.length; i++) {
            if (i > 0) batchJson.append(",");
            batchJson.append("\"").append(assignBatches[i]).append("\"");
        }
        batchJson.append("]");
        mockMvc.perform(post("/api/v1/centre/tutors")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "%s",
                                  "email": "%s",
                                  "password": "TutorPass123",
                                  "roles": ["TUTOR"],
                                  "assignBatchIds": %s
                                }
                                """.formatted(fullName, email, batchJson)))
                .andExpect(status().isCreated());
    }

    private void enrollStudent(String token, UUID batchId, UUID studentId, String enrolledFrom) throws Exception {
        mockMvc.perform(post("/api/v1/batches/" + batchId + "/enrollments")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":\"" + studentId + "\",\"enrolledFrom\":\"" + enrolledFrom + "\"}"))
                .andExpect(status().isCreated());
    }

    private UUID createOneOffSession(String token, UUID batchId, String date, String start, String end) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/batches/" + batchId + "/sessions/one-off")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sessionDate": "%s",
                                  "startTime": "%s:00",
                                  "endTime": "%s:00",
                                  "spansNextDay": false,
                                  "overrideHoliday": true
                                }
                                """.formatted(date, start, end)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private String webhookPayloadJson(String wamid, String status, String timestamp) {
        return """
                {
                  "object": "whatsapp_business_account",
                  "entry": [
                    {
                      "id": "waba-1",
                      "changes": [
                        {
                          "field": "messages",
                          "value": {
                            "messaging_product": "whatsapp",
                            "statuses": [
                              {
                                "id": "%s",
                                "status": "%s",
                                "timestamp": "%s"
                              }
                            ]
                          }
                        }
                      ]
                    }
                  ]
                }
                """.formatted(wamid, status, timestamp);
    }

    private String signHmac(String body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(TEST_APP_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] digest = mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
        return "sha256=" + HexFormat.of().formatHex(digest);
    }

    private String login(String email, String password, String ip) throws Exception {
        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(loginRes.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private String registerActivateAndLogin(
            String centreName,
            String ownerName,
            String email,
            String phone
    ) throws Exception {
        String ip = "10.97." + Math.abs(email.hashCode() % 200) + ".1";
        mockMvc.perform(post("/api/v1/auth/register-centre")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "centreName": "%s",
                                  "ownerFullName": "%s",
                                  "email": "%s",
                                  "phone": "%s",
                                  "address": "10 Learning Lane, Bengaluru",
                                  "password": "SecretPass123",
                                  "timezone": "Asia/Kolkata",
                                  "currencyCode": "INR"
                                }
                                """.formatted(centreName, ownerName, email, phone)))
                .andExpect(status().isCreated());

        String rawActivation = tokenDeliveryService
                .findLatestCaptured(email, AuthTokenType.EMAIL_ACTIVATION)
                .orElseThrow()
                .rawToken();

        mockMvc.perform(post("/api/v1/auth/activate")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + rawActivation + "\"}"))
                .andExpect(status().isOk());

        return login(email, "SecretPass123", ip);
    }
}
