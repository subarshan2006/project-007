package com.tutorflow;

import java.math.BigDecimal;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sprint 12 integration tests covering automatic outbox-queued WhatsApp receipts for verified/approved
 * payments and test result notifications on publish/revision/explicit dispatch, idempotency, consent
 * isolation, and cross-tenant boundaries.
 */
class Sprint12PaymentAndResultNotificationsIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AuthTokenDeliveryService tokenDeliveryService;

    @Autowired
    private RateLimiterService rateLimiterService;

    @MockitoBean
    private WhatsAppGateway whatsAppGateway;

    private AtomicInteger msgSeq;

    @BeforeEach
    void setUp() {
        rateLimiterService.clearAll();
        reset(whatsAppGateway);
        msgSeq = new AtomicInteger(1);
        when(whatsAppGateway.sendTemplate(any())).thenAnswer(invocation ->
                WhatsAppGateway.SendResult.accepted(200, "wamid.s12." + msgSeq.getAndIncrement())
        );
    }

    @Test
    void deliversPaymentReceiptsAndPublishedTestResultsViaOutboxWithConsentAndIdempotency() throws Exception {
        String adminToken = registerActivateAndLogin(
                "Sprint12 Academy", "Owner S12", "s12.admin@tutorflow.test", "+91 9812000001"
        );
        String otherAdminToken = registerActivateAndLogin(
                "Sprint12 Other", "Other S12", "s12.other@tutorflow.test", "+91 9812000002"
        );

        mockMvc.perform(patch("/api/v1/centre")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"whatsappEnabled\":true}"))
                .andExpect(status().isOk());

        UUID batchId = createBatch(adminToken, "Science S12", "Grade 10");
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        String joined = today.minusDays(10).toString();

        UUID sOptedIn = createStudent(
                adminToken, "Kabir S12", "S12-001", "Parent Kabir", "+919812100001", "OPTED_IN"
        );
        UUID sNoConsent = createStudent(
                adminToken, "Meera S12", "S12-002", "Parent Meera", "+919812100002", "NOT_ASKED"
        );
        UUID sExempt = createStudent(
                adminToken, "Ishaan S12", "S12-003", "Parent Ishaan", "+919812100003", "OPTED_IN"
        );
        enrollStudent(adminToken, batchId, sOptedIn, joined);
        enrollStudent(adminToken, batchId, sNoConsent, joined);
        enrollStudent(adminToken, batchId, sExempt, joined);

        // --- 1. Payment Confirmation Receipts ---
        UUID invOpted = createCustomInvoice(adminToken, sOptedIn, today.plusDays(5), "2000.00", "Tuition Fee");
        UUID invNoConsent = createCustomInvoice(adminToken, sNoConsent, today.plusDays(5), "1000.00", "Tuition Fee");

        // 1a. Immediate verified payment with Idempotency-Key -> sends exactly 1 receipt, replay sends 0 extra
        String payPayload = """
                {
                  "studentId": "%s",
                  "amount": 1200.00,
                  "paymentMethod": "UPI",
                  "referenceNumber": "UPI-S12-1",
                  "allocations": [{"invoiceId": "%s", "amount": 1200.00}]
                }
                """.formatted(sOptedIn, invOpted);

        MvcResult pay1 = mockMvc.perform(post("/api/v1/fees/payments")
                        .header("Authorization", "Bearer " + adminToken)
                        .header("Idempotency-Key", "s12-pay-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.verificationStatus").value("VERIFIED"))
                .andReturn();
        String pay1Id = objectMapper.readTree(pay1.getResponse().getContentAsString()).get("id").asText();

        mockMvc.perform(post("/api/v1/fees/payments")
                        .header("Authorization", "Bearer " + adminToken)
                        .header("Idempotency-Key", "s12-pay-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(pay1Id));

        verify(whatsAppGateway, times(1)).sendTemplate(any());

        mockMvc.perform(get("/api/v1/notifications?eventType=PAYMENT_CONFIRMATION&studentId=" + sOptedIn)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].status").value("SENT"))
                .andExpect(jsonPath("$.items[0].referenceType").value("PAYMENT"))
                .andExpect(jsonPath("$.items[0].referenceId").value(pay1Id));

        // 1b. Pending verification payment -> 0 WhatsApp; reject -> 0; new pending + verify approve -> 1 receipt
        MvcResult pendingRejectRes = mockMvc.perform(post("/api/v1/fees/payments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "studentId": "%s",
                                  "amount": 300.00,
                                  "paymentMethod": "CHEQUE",
                                  "referenceNumber": "CHQ-REJ",
                                  "pendingVerification": true,
                                  "allocations": [{"invoiceId": "%s", "amount": 300.00}]
                                }
                                """.formatted(sOptedIn, invOpted)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.verificationStatus").value("PENDING_VERIFICATION"))
                .andReturn();
        UUID pendingRejectId = UUID.fromString(
                objectMapper.readTree(pendingRejectRes.getResponse().getContentAsString()).get("id").asText()
        );
        verify(whatsAppGateway, times(1)).sendTemplate(any());

        mockMvc.perform(post("/api/v1/fees/payments/" + pendingRejectId + "/verify")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approve\":false,\"notes\":\"Cheque bounced\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verificationStatus").value("REJECTED"));
        verify(whatsAppGateway, times(1)).sendTemplate(any());

        MvcResult pendingApproveRes = mockMvc.perform(post("/api/v1/fees/payments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "studentId": "%s",
                                  "amount": 500.00,
                                  "paymentMethod": "CHEQUE",
                                  "referenceNumber": "CHQ-OK",
                                  "pendingVerification": true,
                                  "allocations": [{"invoiceId": "%s", "amount": 500.00}]
                                }
                                """.formatted(sOptedIn, invOpted)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID pendingApproveId = UUID.fromString(
                objectMapper.readTree(pendingApproveRes.getResponse().getContentAsString()).get("id").asText()
        );
        verify(whatsAppGateway, times(1)).sendTemplate(any());

        mockMvc.perform(post("/api/v1/fees/payments/" + pendingApproveId + "/verify")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approve\":true,\"notes\":\"Cleared\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verificationStatus").value("VERIFIED"));
        verify(whatsAppGateway, times(2)).sendTemplate(any());

        // 1c. Opt-out / NOT_ASKED guardian: payment succeeds 201, notification logged FAILED (NO_CONSENT)
        mockMvc.perform(post("/api/v1/fees/payments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "studentId": "%s",
                                  "amount": 500.00,
                                  "paymentMethod": "CASH",
                                  "allocations": [{"invoiceId": "%s", "amount": 500.00}]
                                }
                                """.formatted(sNoConsent, invNoConsent)))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/v1/notifications?eventType=PAYMENT_CONFIRMATION&studentId=" + sNoConsent)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].status").value("FAILED"))
                .andExpect(jsonPath("$.items[0].failureCode").value("NO_CONSENT"));

        // 1d. Explicit sendWhatsAppReceipt: false skips receipt notification
        mockMvc.perform(post("/api/v1/fees/payments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "studentId": "%s",
                                  "amount": 100.00,
                                  "paymentMethod": "CASH",
                                  "sendWhatsAppReceipt": false,
                                  "allocations": [{"invoiceId": "%s", "amount": 100.00}]
                                }
                                """.formatted(sOptedIn, invOpted)))
                .andExpect(status().isCreated());
        verify(whatsAppGateway, times(2)).sendTemplate(any());

        // --- 2. Exam / Test Result Notifications ---
        reset(whatsAppGateway);
        when(whatsAppGateway.sendTemplate(any())).thenAnswer(invocation ->
                WhatsAppGateway.SendResult.accepted(200, "wamid.s12." + msgSeq.getAndIncrement())
        );

        MvcResult testRes = mockMvc.perform(post("/api/v1/academics/tests")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "batchId": "%s",
                                  "subjectName": "Science",
                                  "title": "Midterm Exam",
                                  "testDate": "%s",
                                  "maxMarks": 100,
                                  "passingMarks": 40,
                                  "gradingPolicy": "PERCENTAGE",
                                  "publishImmediately": false
                                }
                                """.formatted(batchId, today)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID testId = UUID.fromString(objectMapper.readTree(testRes.getResponse().getContentAsString()).get("id").asText());

        // 2a. Save results while DRAFT -> 0 WhatsApp sent; calling /notify-results on DRAFT -> 409 CONFLICT
        mockMvc.perform(put("/api/v1/academics/tests/" + testId + "/results")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "publishTest": false,
                                  "entries": [
                                    {"studentId": "%s", "attendanceStatus": "APPEARED", "marksObtained": 86},
                                    {"studentId": "%s", "attendanceStatus": "ABSENT"},
                                    {"studentId": "%s", "attendanceStatus": "EXEMPT"}
                                  ]
                                }
                                """.formatted(sOptedIn, sNoConsent, sExempt)))
                .andExpect(status().isOk());
        verify(whatsAppGateway, times(0)).sendTemplate(any());

        mockMvc.perform(post("/api/v1/academics/tests/" + testId + "/notify-results")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());

        // 2b. Publish test via PATCH -> notifies eligible non-EXEMPT students (sOptedIn sent, sNoConsent failed NO_CONSENT, sExempt skipped)
        mockMvc.perform(patch("/api/v1/academics/tests/" + testId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"publish\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));

        verify(whatsAppGateway, times(1)).sendTemplate(any());

        mockMvc.perform(get("/api/v1/notifications?eventType=TEST_RESULT_PUBLISHED")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2)); // sOptedIn (SENT) + sNoConsent (FAILED NO_CONSENT), sExempt skipped!

        // 2c. Revise published marks with notifyParents=false -> 0 extra sends; revise with notifyParents=true -> 1 send
        mockMvc.perform(put("/api/v1/academics/tests/" + testId + "/results")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "notifyParents": false,
                                  "entries": [
                                    {
                                      "studentId": "%s",
                                      "attendanceStatus": "APPEARED",
                                      "marksObtained": 88,
                                      "revisionReason": "Typo fix"
                                    }
                                  ]
                                }
                                """.formatted(sOptedIn)))
                .andExpect(status().isOk());
        verify(whatsAppGateway, times(1)).sendTemplate(any());

        mockMvc.perform(put("/api/v1/academics/tests/" + testId + "/results")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "notifyParents": true,
                                  "entries": [
                                    {
                                      "studentId": "%s",
                                      "attendanceStatus": "APPEARED",
                                      "marksObtained": 90,
                                      "revisionReason": "Bonus question credit"
                                    }
                                  ]
                                }
                                """.formatted(sOptedIn)))
                .andExpect(status().isOk());
        verify(whatsAppGateway, times(2)).sendTemplate(any());

        // 2d. Explicit notify-results endpoint & cross-tenant isolation
        mockMvc.perform(post("/api/v1/academics/tests/" + testId + "/notify-results")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eligibleCount").value(2))
                .andExpect(jsonPath("$.sentCount").value(1))
                .andExpect(jsonPath("$.skippedOrFailedCount").value(1));

        mockMvc.perform(post("/api/v1/academics/tests/" + testId + "/notify-results")
                        .header("Authorization", "Bearer " + otherAdminToken))
                .andExpect(status().isNotFound());

        // Student Profile communications tab reflects payment receipts + test result updates
        mockMvc.perform(get("/api/v1/students/" + sOptedIn + "/profile")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.communications.notificationsCount").value(5));
    }

    private String registerActivateAndLogin(String centreName, String ownerName, String email, String phone)
            throws Exception {
        String ip = "10.112." + Math.abs(email.hashCode() % 200) + ".1";
        mockMvc.perform(post("/api/v1/auth/register-centre")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "centreName": "%s",
                                  "ownerFullName": "%s",
                                  "email": "%s",
                                  "phone": "%s",
                                  "address": "12 Learning Lane, Bengaluru",
                                  "password": "Password123!",
                                  "timezone": "Asia/Kolkata",
                                  "currencyCode": "INR"
                                }
                                """.formatted(centreName, ownerName, email, phone)))
                .andExpect(status().isCreated());

        String token = tokenDeliveryService.findLatestCaptured(email, AuthTokenType.EMAIL_ACTIVATION)
                .orElseThrow().rawToken();
        mockMvc.perform(post("/api/v1/auth/activate")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + token + "\"}"))
                .andExpect(status().isOk());

        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", ip)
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
                                  "subjects": ["Science"]
                                }
                                """.formatted(name, grade)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID createStudent(
            String token, String fullName, String admissionNumber,
            String guardianName, String phone, String consentStatus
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
                                        "whatsappEnabled": true,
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
                                guardianName, phone, phone, consentStatus
                        )))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode root = objectMapper.readTree(res.getResponse().getContentAsString());
        return UUID.fromString(root.get("id").asText());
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
