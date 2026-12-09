package com.tutorflow;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.identity.domain.AuthTokenType;
import com.tutorflow.identity.security.RateLimiterService;
import com.tutorflow.identity.service.AuthTokenDeliveryService;
import com.tutorflow.notification.service.WhatsAppGateway;
import com.tutorflow.tenant.domain.Tenant;
import com.tutorflow.tenant.domain.TenantStatus;
import com.tutorflow.tenant.repository.TenantRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sprint 10 verification suite covering:
 * security headers & token tampering, malformed webhook resilience, rate-limit lockout,
 * tenant suspension & reactivation, GDPR/DPDP student PII anonymization & privacy export,
 * optimistic locking concurrency conflicts, WhatsApp provider outage tolerance,
 * operational monitoring telemetry, and representative 50-student bulk scale + reconciliation.
 */
class Sprint10SecurityAndResilienceIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AuthTokenDeliveryService tokenDeliveryService;

    @Autowired
    private RateLimiterService rateLimiterService;

    @Autowired
    private TenantRepository tenantRepository;

    @MockitoSpyBean
    private WhatsAppGateway whatsAppGateway;

    @BeforeEach
    void setUp() {
        rateLimiterService.clearAll();
        Mockito.reset(whatsAppGateway);
    }

    @Test
    void verifiesSecurityHardeningSuspensionPrivacyAnonymizationResilienceAndScale() throws Exception {
        String adminToken = registerActivateAndLogin(
                "Sprint10 Academy", "Owner S10", "s10.admin@tutorflow.test", "+91 9900000001"
        );
        String otherAdminToken = registerActivateAndLogin(
                "Sprint10 Other", "Other S10", "s10.other@tutorflow.test", "+91 9900000002"
        );

        // 1. Defensive HTTP security headers & fail-closed JWT / Tenant isolation / Webhook signature checks
        MvcResult meRes = mockMvc.perform(get("/api/v1/centre")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Referrer-Policy", "strict-origin-when-cross-origin"))
                .andExpect(header().exists("Content-Security-Policy"))
                .andReturn();
        UUID tenantId = UUID.fromString(objectMapper.readTree(meRes.getResponse().getContentAsString()).get("id").asText());

        // Tampered JWT fails closed (401)
        mockMvc.perform(get("/api/v1/centre")
                        .header("Authorization", "Bearer " + adminToken + "tampered"))
                .andExpect(status().isUnauthorized());

        // Cross-tenant forged X-Tenant-Id header rejected cleanly (403)
        mockMvc.perform(get("/api/v1/centre")
                        .header("Authorization", "Bearer " + adminToken)
                        .header("X-Tenant-Id", UUID.randomUUID().toString()))
                .andExpect(status().isForbidden());

        // Malformed / unsigned WhatsApp webhook rejected cleanly (401) without crashing
        mockMvc.perform(post("/api/v1/webhooks/whatsapp")
                        .header("X-Hub-Signature-256", "sha256=invalidhex")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"malformed_json\":"))
                .andExpect(status().isUnauthorized());

        // Brute-force login lockout enforcement (5 failed logins -> 6th returns 429)
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .header("X-Forwarded-For", "198.51.100.77")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"s10.admin@tutorflow.test\",\"password\":\"WrongPass123\"}"))
                    .andExpect(status().isUnauthorized());
        }
        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", "198.51.100.77")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"s10.admin@tutorflow.test\",\"password\":\"WrongPass123\"}"))
                .andExpect(status().isTooManyRequests());

        // 2. Tenant suspension blocks active JWT tokens immediately (403), reactivation restores access
        Tenant tenant = tenantRepository.findById(tenantId).orElseThrow();
        tenant.setStatus(TenantStatus.SUSPENDED);
        tenantRepository.saveAndFlush(tenant);

        mockMvc.perform(get("/api/v1/centre")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isForbidden());

        tenant.setStatus(TenantStatus.ACTIVE);
        tenantRepository.saveAndFlush(tenant);

        mockMvc.perform(get("/api/v1/centre")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        // 3. Scale & Resilience Benchmark (50 students: bulk attendance, concurrent conflict, monthly invoices, large reports, anonymization)
        mockMvc.perform(patch("/api/v1/centre")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"whatsappEnabled\":true}"))
                .andExpect(status().isOk());

        UUID bulkBatchId = createBatch(adminToken, "Scale Batch 50", "Grade 10");
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        String billingMonth = today.toString().substring(0, 7);
        String joinDate = today.withDayOfMonth(1).toString();

        mockMvc.perform(post("/api/v1/fees/structures")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "batchId": "%s",
                                  "code": "SCALE_MONTHLY",
                                  "name": "Standard Monthly Tuition",
                                  "billingFrequency": "MONTHLY",
                                  "amount": 1500.00,
                                  "dueDayOfMonth": 15,
                                  "effectiveFrom": "%s",
                                  "effectiveTo": null,
                                  "prorationPolicy": "FULL_MONTH",
                                  "lateFeeAmount": 0.00,
                                  "lateFeeGraceDays": 5
                                }
                                """.formatted(bulkBatchId, joinDate)))
                .andExpect(status().isCreated());

        List<UUID> studentIds = new ArrayList<>(50);
        for (int i = 1; i <= 50; i++) {
            String phone = String.format("+919910%06d", i);
            UUID sId = createStudent(adminToken, "Scale Student " + i, String.format("S10-%03d", i), joinDate, phone);
            enrollStudent(adminToken, bulkBatchId, sId, joinDate);
            studentIds.add(sId);
        }

        UUID sessionId = createOneOffSession(adminToken, bulkBatchId, today.toString(), "14:00", "15:00");

        // Build 50-entry bulk attendance payload (1 absent to test WhatsApp outage tolerance without rolling back attendance)
        StringBuilder entriesJson = new StringBuilder("[");
        for (int i = 0; i < studentIds.size(); i++) {
            if (i > 0) entriesJson.append(",");
            String st = (i == 0) ? "ABSENT" : "PRESENT";
            entriesJson.append("{\"studentId\":\"").append(studentIds.get(i)).append("\",\"status\":\"").append(st).append("\"}");
        }
        entriesJson.append("]");

        // Verify optimistic version conflict (expectedVersion=999 -> 409 CONFLICT)
        mockMvc.perform(post("/api/v1/attendance/sessions/" + sessionId + "/finalize")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "expectedVersion": 999,
                                  "confirmBulkMark": true,
                                  "entries": %s
                                }
                                """.formatted(entriesJson)))
                .andExpect(status().isConflict());

        Mockito.doThrow(new RuntimeException("Simulated WhatsApp Cloud API outage"))
                .when(whatsAppGateway).sendTemplate(any());

        Instant scaleStart = Instant.now();
        mockMvc.perform(post("/api/v1/attendance/sessions/" + sessionId + "/finalize")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "expectedVersion": 0,
                                  "confirmBulkMark": true,
                                  "entries": %s
                                }
                                """.formatted(entriesJson)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.finalized").value(true));

        // Outbox dispatch runs cleanly even during external WhatsApp outage without throwing 500
        mockMvc.perform(post("/api/v1/notifications/dispatch-now")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        // Monthly invoice generation across 50 students
        mockMvc.perform(post("/api/v1/fees/invoices/generate-monthly")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"billingMonth\":\"" + billingMonth + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.invoicesCreated").value(50));

        // Export 50-row monthly attendance PDF + XLSX and verify finance reconciliation
        MvcResult pdfRes = mockMvc.perform(get("/api/v1/reports/export?reportType=MONTHLY_ATTENDANCE&format=PDF&month=" + billingMonth)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(pdfRes.getResponse().getContentAsByteArray()).isNotEmpty();

        MvcResult xlsxRes = mockMvc.perform(get("/api/v1/reports/export?reportType=FINANCE&format=XLSX")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(xlsxRes.getResponse().getContentAsByteArray()).isNotEmpty();

        long elapsedMs = Duration.between(scaleStart, Instant.now()).toMillis();
        assertThat(elapsedMs).isLessThan(15_000L);

        // 4. Privacy Anonymization & Portability Export while preserving full financial ledger integrity
        UUID anonymizeTargetId = studentIds.getFirst();
        mockMvc.perform(post("/api/v1/students/" + anonymizeTargetId + "/anonymize")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Guardian deletion compliance request\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"))
                .andExpect(jsonPath("$.fullName").value("Anonymized Student " + anonymizeTargetId.toString().substring(0, 8)));

        // Other tenant cannot access our privacy export or monitoring snapshot
        mockMvc.perform(get("/api/v1/system/privacy-export")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalStudentRecords").value(50))
                .andExpect(jsonPath("$.archivedStudents").value(1));

        mockMvc.perform(get("/api/v1/system/monitoring")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ledgerReconciled").value(true));

        MvcResult otherMonitor = mockMvc.perform(get("/api/v1/system/privacy-export")
                        .header("Authorization", "Bearer " + otherAdminToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode otherExport = objectMapper.readTree(otherMonitor.getResponse().getContentAsString());
        assertThat(otherExport.get("totalStudentRecords").asInt()).isZero();
    }

    private UUID createStudent(
            String token, String fullName, String admNo, String joiningDate, String phone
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
                                        "fullName": "Parent %s",
                                        "primaryPhone": "%s",
                                        "whatsappEnabled": true,
                                        "whatsappNumber": "%s",
                                        "consentStatus": "OPTED_IN",
                                        "preferredLanguage": "en"
                                      }
                                    }
                                  ]
                                }
                                """.formatted(fullName, admNo, joiningDate, admNo, phone, phone)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID createBatch(String token, String name, String grade) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/batches")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"grade\":\"" + grade + "\",\"subjects\":[\"Maths\"]}"))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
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
            String centreName, String ownerName, String email, String phone
    ) throws Exception {
        String ip = "10.100." + Math.abs(email.hashCode() % 200) + ".1";
        mockMvc.perform(post("/api/v1/auth/register-centre")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "centreName": "%s",
                                  "ownerFullName": "%s",
                                  "email": "%s",
                                  "phone": "%s",
                                  "address": "10 Security Boulevard, Bengaluru",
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
