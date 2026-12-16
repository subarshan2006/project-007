package com.tutorflow;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.identity.domain.AuthTokenType;
import com.tutorflow.identity.security.RateLimiterService;
import com.tutorflow.identity.service.AuthTokenDeliveryService;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sprint 11 integration tests verifying unified outbox-backed WhatsApp dispatch for fee reminders,
 * academic remarks, and multi-category announcements, exponential-backoff retries on transient provider
 * failures, settled-invoice pre-dispatch cancellation guards, generic manual retry across non-attendance
 * categories, and eventType log filtering.
 */
class Sprint11UnifiedNotificationsIntegrationTest extends AbstractPostgresIntegrationTest {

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

    @MockitoBean
    private WhatsAppGateway whatsAppGateway;

    private AtomicInteger msgSeq;

    @BeforeEach
    void setUp() {
        rateLimiterService.clearAll();
        reset(whatsAppGateway);
        msgSeq = new AtomicInteger(1);
        when(whatsAppGateway.sendTemplate(any())).thenAnswer(invocation ->
                WhatsAppGateway.SendResult.accepted(200, "wamid.s11." + msgSeq.getAndIncrement())
        );
    }

    @Test
    void unifiesFeeRemindersRemarksAnnouncementsOntoOutboxWithGenericRetryAndGuards() throws Exception {
        String adminToken = registerActivateAndLogin(
                "Sprint11 Academy", "Owner S11", "s11.admin@tutorflow.test", "+91 9811000001"
        );
        mockMvc.perform(patch("/api/v1/centre")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"whatsappEnabled\":true}"))
                .andExpect(status().isOk());

        UUID batchId = createBatch(adminToken, "Math S11", "Grade 10");
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        String joined = today.minusDays(10).toString();

        // Student A: OPTED_IN guardian
        UUID sOptedIn = createStudentWithInlineGuardian(
                adminToken, "Aarav S11", "S11-001", "Parent Aarav", "+919811100001",
                "OPTED_IN", true
        );
        enrollStudent(adminToken, batchId, sOptedIn, joined);

        // Student B: NOT_ASKED initially, later updated to OPTED_IN for generic retry test
        StudentWithGuardian sNoConsent = createStudentAndReturnGuardian(
                adminToken, "Riya S11", "S11-002", "Parent Riya", "+919811100002",
                "NOT_ASKED", true
        );
        enrollStudent(adminToken, batchId, sNoConsent.studentId(), joined);

        // Create two custom invoices due today so FeeReminderService picks up DUE_DATE
        UUID invA = createCustomInvoice(adminToken, sOptedIn, today, "1500.00", "Tuition A");
        UUID invB = createCustomInvoice(adminToken, sNoConsent.studentId(), today, "1500.00", "Tuition B");

        // 1. Simulate transient 429 on first fee reminder dispatch -> must queue for retry, NOT permanently fail
        when(whatsAppGateway.sendTemplate(any())).thenReturn(
                WhatsAppGateway.SendResult.transientFailure(429, "RATE_LIMITED", "Rate limited", Instant.now().minusSeconds(1))
        );

        mockMvc.perform(post("/api/v1/fees/reminders/run?asOfDate=" + today)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sentCount").value(0))
                .andExpect(jsonPath("$.skippedCount").value(1)); // sNoConsent skipped (NO_CONSENT); sOptedIn queued for retry!

        // Verify Notification for invA is QUEUED with eventType=FEE_REMINDER_DUE_DATE & referenceType=FEE_INVOICE
        MvcResult feeQueuedRes = mockMvc.perform(get("/api/v1/notifications?eventType=FEE_REMINDER&status=QUEUED")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].eventType").value("FEE_REMINDER_DUE_DATE"))
                .andExpect(jsonPath("$.items[0].referenceType").value("FEE_INVOICE"))
                .andExpect(jsonPath("$.items[0].referenceId").value(invA.toString()))
                .andExpect(jsonPath("$.items[0].retryCount").value(1))
                .andReturn();
        String feeNotifIdA = objectMapper.readTree(feeQueuedRes.getResponse().getContentAsString())
                .get("items").get(0).get("id").asText();

        // Provider recovers -> worker dispatch-now delivers the queued fee reminder!
        when(whatsAppGateway.sendTemplate(any())).thenAnswer(invocation ->
                WhatsAppGateway.SendResult.accepted(200, "wamid.s11." + msgSeq.getAndIncrement())
        );
        jdbcTemplate.update("UPDATE notifications SET next_attempt_at = NOW() - INTERVAL '1 second' WHERE id = ?",
                UUID.fromString(feeNotifIdA));

        mockMvc.perform(post("/api/v1/notifications/dispatch-now")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sentCount").value(1));

        // 2. Generic manual retry on non-attendance FAILED notification (sNoConsent fee reminder)
        MvcResult failedListRes = mockMvc.perform(get("/api/v1/notifications?eventType=FEE_REMINDER&status=FAILED")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].failureCode").value("NO_CONSENT"))
                .andReturn();
        UUID failedNotifIdB = UUID.fromString(objectMapper.readTree(failedListRes.getResponse().getContentAsString())
                .get("items").get(0).get("id").asText());

        // Fix guardian consent -> generic retry succeeds!
        mockMvc.perform(patch("/api/v1/guardians/" + sNoConsent.guardianId())
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"consentStatus\":\"OPTED_IN\",\"consentSource\":\"PARENT_FORM\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/notifications/" + failedNotifIdB + "/retry")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("QUEUED"));

        // 3. Pre-dispatch settled-invoice guard: pay invB in full BEFORE dispatch-now runs -> cancelled without gateway call
        mockMvc.perform(post("/api/v1/fees/payments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "studentId": "%s",
                                  "amount": 1500.00,
                                  "paymentMethod": "CASH",
                                  "allocations": [{"invoiceId": "%s", "amount": 1500.00}]
                                }
                                """.formatted(sNoConsent.studentId(), invB)))
                .andExpect(status().isCreated());

        reset(whatsAppGateway);
        mockMvc.perform(post("/api/v1/notifications/dispatch-now")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cancelledCount").value(1));
        verify(whatsAppGateway, times(0)).sendTemplate(any());

        mockMvc.perform(get("/api/v1/notifications?studentId=" + sNoConsent.studentId() + "&status=CANCELLED")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].failureCode").value("INVOICE_SETTLED"));

        // 4. Multi-category announcements (GENERAL then TEST_ALERT) must not collide on CENTRE_ANNOUNCEMENT_V1
        when(whatsAppGateway.sendTemplate(any())).thenAnswer(invocation ->
                WhatsAppGateway.SendResult.accepted(200, "wamid.s11." + msgSeq.getAndIncrement())
        );
        mockMvc.perform(post("/api/v1/announcements")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Holiday Notice",
                                  "messageBody": "Centre closed on Sunday.",
                                  "audienceScope": "CENTRE_WIDE",
                                  "category": "GENERAL",
                                  "dispatchNow": true
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sentCount").value(2));

        mockMvc.perform(post("/api/v1/announcements")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Unit Test Alert",
                                  "messageBody": "Unit test scheduled next Friday.",
                                  "audienceScope": "CENTRE_WIDE",
                                  "category": "TEST_ALERT",
                                  "dispatchNow": true
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sentCount").value(2));

        // 5. Academic remark -> outbox-backed WhatsApp dispatch + eventType filter
        MvcResult remarkRes = mockMvc.perform(post("/api/v1/academics/remarks")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "studentId": "%s",
                                  "batchId": "%s",
                                  "remarkText": "Great focus in algebra.",
                                  "publishImmediately": true
                                }
                                """.formatted(sOptedIn, batchId)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID remarkId = UUID.fromString(objectMapper.readTree(remarkRes.getResponse().getContentAsString()).get("id").asText());

        mockMvc.perform(post("/api/v1/academics/remarks/" + remarkId + "/send-parent")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deliveredAt").isNotEmpty());

        mockMvc.perform(get("/api/v1/notifications?eventType=ACADEMIC_REMARK")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].referenceType").value("TUTOR_REMARK"))
                .andExpect(jsonPath("$.items[0].referenceId").value(remarkId.toString()))
                .andExpect(jsonPath("$.items[0].status").value("SENT"));

        mockMvc.perform(get("/api/v1/notifications?eventType=ANNOUNCEMENT")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(4));

        // Verify outbox_events rows were used for WHATSAPP_NOTIFICATION_REQUESTED and marked DISPATCHED
        Integer dispatchedOutboxCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE event_type = 'WHATSAPP_NOTIFICATION_REQUESTED' AND status = 'DISPATCHED'",
                Integer.class
        );
        assertThat(dispatchedOutboxCount).isGreaterThanOrEqualTo(7);
    }

    private record StudentWithGuardian(UUID studentId, UUID guardianId) {
    }

    private String registerActivateAndLogin(String centreName, String ownerName, String email, String phone) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register-centre")
                        .header("X-Forwarded-For", "10.111.0.1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "centreName": "%s",
                                  "ownerFullName": "%s",
                                  "email": "%s",
                                  "phone": "%s",
                                  "address": "10 Learning Lane, Bengaluru",
                                  "password": "Password123!",
                                  "timezone": "Asia/Kolkata",
                                  "currencyCode": "INR"
                                }
                                """.formatted(centreName, ownerName, email, phone)))
                .andExpect(status().isCreated());

        String token = tokenDeliveryService.findLatestCaptured(email, AuthTokenType.EMAIL_ACTIVATION)
                .orElseThrow().rawToken();
        mockMvc.perform(post("/api/v1/auth/activate")
                        .header("X-Forwarded-For", "10.111.0.1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + token + "\"}"))
                .andExpect(status().isOk());

        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", "10.111.0.2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123!\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(loginRes.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private UUID createBatch(String token, String name, String grade) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/batches")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "%s",
                                  "grade": "%s",
                                  "subjects": ["Mathematics"]
                                }
                                """.formatted(name, grade)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID createStudentWithInlineGuardian(
            String token, String fullName, String admissionNumber, String guardianName,
            String guardianPhone, String consentStatus, boolean whatsappEnabled
    ) throws Exception {
        return createStudentAndReturnGuardian(
                token, fullName, admissionNumber, guardianName, guardianPhone, consentStatus, whatsappEnabled
        ).studentId();
    }

    private StudentWithGuardian createStudentAndReturnGuardian(
            String token, String fullName, String admissionNumber, String guardianName,
            String guardianPhone, String consentStatus, boolean whatsappEnabled
    ) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/students")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "%s",
                                  "admissionNumber": "%s",
                                  "grade": "Grade 10",
                                  "joiningDate": "%s",
                                  "guardians": [
                                    {
                                      "relationship": "MOTHER",
                                      "primaryContact": true,
                                      "receivesNotifications": true,
                                      "newGuardian": {
                                        "fullName": "%s",
                                        "primaryPhone": "%s",
                                        "whatsappEnabled": %s,
                                        "whatsappNumber": "%s",
                                        "consentStatus": "%s",
                                        "consentSource": "ADMISSION_FORM",
                                        "preferredLanguage": "en"
                                      }
                                    }
                                  ]
                                }
                                """.formatted(
                                fullName, admissionNumber, LocalDate.now(ZoneId.of("Asia/Kolkata")).minusDays(15),
                                guardianName, guardianPhone, whatsappEnabled, guardianPhone, consentStatus
                        )))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode root = objectMapper.readTree(res.getResponse().getContentAsString());
        UUID studentId = UUID.fromString(root.get("id").asText());
        UUID guardianId = UUID.fromString(root.get("guardians").get(0).get("guardianId").asText());
        return new StudentWithGuardian(studentId, guardianId);
    }

    private void enrollStudent(String token, UUID batchId, UUID studentId, String enrolledFrom) throws Exception {
        mockMvc.perform(post("/api/v1/batches/" + batchId + "/enrollments")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "studentId": "%s",
                                  "enrolledFrom": "%s"
                                }
                                """.formatted(studentId, enrolledFrom)))
                .andExpect(status().isCreated());
    }

    private UUID createCustomInvoice(String token, UUID studentId, LocalDate dueDate, String amount, String desc)
            throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/fees/invoices/custom")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "studentId": "%s",
                                  "issueDate": "%s",
                                  "dueDate": "%s",
                                  "items": [
                                    { "description": "%s", "quantity": 1, "unitAmount": %s }
                                  ]
                                }
                                """.formatted(studentId, dueDate, dueDate, desc, new BigDecimal(amount))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }
}
