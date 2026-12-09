package com.tutorflow;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lowagie.text.pdf.PdfReader;
import com.tutorflow.identity.domain.AuthTokenType;
import com.tutorflow.identity.security.RateLimiterService;
import com.tutorflow.identity.service.AuthTokenDeliveryService;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end Sprint 8 Reports & Analytics integration tests against PostgreSQL + Flyway V10:
 * daily/monthly attendance, finance reconciliation, centre admin & student reports,
 * cancelled-session & empty-state handling, WhatsApp alert metrics, branded PDF & Apache POI XLSX exports
 * with OWASP formula-injection sanitization, async point-in-time snapshot jobs under concurrent edits,
 * tutor assigned-only RBAC boundaries (403 on centre-wide/finance/unassigned), and tenant isolation.
 */
class Sprint8ReportsIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AuthTokenDeliveryService tokenDeliveryService;

    @Autowired
    private RateLimiterService rateLimiterService;

    @BeforeEach
    void setUp() {
        rateLimiterService.clearAll();
    }

    @Test
    void verifiesReconciledReportsBrandedExportsAsyncSnapshotsFormulaSafetyRbacAndIsolation() throws Exception {
        String adminToken = registerActivateAndLogin(
                "Sprint8 Academy", "Owner S8", "s8.admin@tutorflow.test", "+91 9880000001"
        );
        String otherAdminToken = registerActivateAndLogin(
                "Sprint8 Other", "Other S8", "s8.other@tutorflow.test", "+91 9880000002"
        );

        // 1. Empty state check cleanly handles brand new centre with zero records
        mockMvc.perform(get("/api/v1/reports/attendance/daily").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scheduledSessions").value(0))
                .andExpect(jsonPath("$.overallAttendanceRate").value(0.0));

        mockMvc.perform(get("/api/v1/reports/finance").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalInvoices").value(0))
                .andExpect(jsonPath("$.reconciled").value(true));

        // Configure WhatsApp enabled + HALF_DAY late policy
        mockMvc.perform(patch("/api/v1/centre")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"whatsappEnabled\":true,\"attendanceLatePolicy\":\"HALF_DAY\"}"))
                .andExpect(status().isOk());

        UUID batchAssigned = createBatch(adminToken, "Maths Assigned S8", "Grade 10");
        UUID batchUnassigned = createBatch(adminToken, "Science Admin S8", "Grade 10");
        createTutorAccount(adminToken, "Tutor S8", "t1.s8@tutorflow.test", batchAssigned);
        String tutorToken = login("t1.s8@tutorflow.test", "TutorPass123", "10.99.0.10");

        LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        String billingMonth = today.toString().substring(0, 7);
        String joined = today.minusDays(5).toString();

        // Student 1 has formula-injection payload in fullName to verify export sanitization
        UUID s1Assigned = createStudentWithGuardian(adminToken, "=cmd|' /C calc'!A0", "S8-001", joined, "+919881000001");
        UUID s2Assigned = createStudentWithGuardian(adminToken, "Diya S8", "S8-002", joined, "+919881000002");
        UUID s3Unassigned = createStudentWithGuardian(adminToken, "Kabir Unassigned", "S8-003", joined, "+919881000003");

        enrollStudent(adminToken, batchAssigned, s1Assigned, joined);
        enrollStudent(adminToken, batchAssigned, s2Assigned, joined);
        enrollStudent(adminToken, batchUnassigned, s3Unassigned, joined);

        // Create 1 active session in batchAssigned, 1 cancelled session in batchAssigned, and 1 active in batchUnassigned
        UUID sessAssigned = createOneOffSession(adminToken, batchAssigned, today.toString(), "10:00", "11:00");
        UUID sessCancelled = createOneOffSession(adminToken, batchAssigned, today.plusDays(1).toString(), "10:00", "11:00");
        UUID sessUnassigned = createOneOffSession(adminToken, batchUnassigned, today.toString(), "12:00", "13:00");

        mockMvc.perform(post("/api/v1/class-sessions/" + sessCancelled + "/cancel")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Public holiday conflict\"}"))
                .andExpect(status().isOk());

        // Finalize attendance: s1=PRESENT, s2=ABSENT (emits WhatsApp absent alert); s3=LATE (50% HALF_DAY)
        mockMvc.perform(post("/api/v1/attendance/sessions/" + sessAssigned + "/finalize")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "expectedVersion": 0,
                                  "entries": [
                                    { "studentId": "%s", "status": "PRESENT" },
                                    { "studentId": "%s", "status": "ABSENT" }
                                  ]
                                }
                                """.formatted(s1Assigned, s2Assigned)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/attendance/sessions/" + sessUnassigned + "/finalize")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "expectedVersion": 0,
                                  "entries": [
                                    { "studentId": "%s", "status": "LATE" }
                                  ]
                                }
                                """.formatted(s3Unassigned)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/notifications/dispatch-now").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sentCount").value(1));

        // 2. Finance setup: custom invoices + partial payment + refund -> verify report matches Sprint 7 ledger
        UUID inv1Id = createCustomInvoice(adminToken, s1Assigned, today.toString(), today.plusDays(10).toString(), "Term 1 Tuition", "3000.00");
        MvcResult payRes = mockMvc.perform(post("/api/v1/fees/payments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "studentId": "%s",
                                  "amount": 2000.00,
                                  "paymentMethod": "UPI",
                                  "referenceNumber": "UTR-S8-2000"
                                }
                                """.formatted(s1Assigned)))
                .andExpect(status().isCreated())
                .andReturn();
        String pay1Id = objectMapper.readTree(payRes.getResponse().getContentAsString()).get("id").asText();

        mockMvc.perform(post("/api/v1/fees/adjustments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "invoiceId": "%s",
                                  "paymentId": "%s",
                                  "adjustmentType": "REFUND",
                                  "amount": 500.00,
                                  "reason": "Sibling fee overlap refund"
                                }
                                """.formatted(inv1Id, pay1Id)))
                .andExpect(status().isCreated());

        // 3. Verify all 5 Reports reconcile accurately
        mockMvc.perform(get("/api/v1/reports/attendance/daily?date=" + today)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scheduledSessions").value(2))
                .andExpect(jsonPath("$.finalizedSessions").value(2))
                .andExpect(jsonPath("$.totalPresent").value(1))
                .andExpect(jsonPath("$.totalAbsent").value(1))
                .andExpect(jsonPath("$.totalLate").value(1))
                .andExpect(jsonPath("$.overallAttendanceRate").value(50.0)) // (1 + 0 + 0.5) / 3 = 50.0%
                .andExpect(jsonPath("$.notificationSummary.sentCount").value(1))
                .andExpect(jsonPath("$.batchBreakdown.length()").value(2));

        mockMvc.perform(get("/api/v1/reports/attendance/monthly?month=" + billingMonth)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalActiveSessions").value(2))
                .andExpect(jsonPath("$.cancelledSessions").value(1))
                .andExpect(jsonPath("$.overallAttendanceRate").value(50.0))
                .andExpect(jsonPath("$.studentComparison.length()").value(3));

        mockMvc.perform(get("/api/v1/reports/finance?fromDate=" + today.minusDays(1) + "&toDate=" + today.plusDays(1))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalBilled").value(3000.00))
                .andExpect(jsonPath("$.totalRefunded").value(500.00))
                .andExpect(jsonPath("$.netCollected").value(1500.00))
                .andExpect(jsonPath("$.totalOutstanding").value(1500.00))
                .andExpect(jsonPath("$.reconciled").value(true));

        mockMvc.perform(get("/api/v1/reports/centre?fromDate=" + today.minusDays(10) + "&toDate=" + today.plusDays(10))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeStudents").value(3))
                .andExpect(jsonPath("$.newAdmissionsInPeriod").value(3))
                .andExpect(jsonPath("$.activeBatches").value(2))
                .andExpect(jsonPath("$.activeTutors").value(1));

        mockMvc.perform(get("/api/v1/reports/students/" + s1Assigned)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attendancePresent").value(1))
                .andExpect(jsonPath("$.totalBilled").value(3000.00))
                .andExpect(jsonPath("$.outstandingBalance").value(1500.00));

        // 4. Direct Branded PDF, Excel (.xlsx) & CSV Export + Formula Injection Verification
        byte[] pdfBytes = mockMvc.perform(get("/api/v1/reports/export?reportType=MONTHLY_ATTENDANCE&format=PDF&month=" + billingMonth)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        try (PdfReader reader = new PdfReader(pdfBytes)) {
            assertThat(reader.getNumberOfPages()).isGreaterThanOrEqualTo(1);
        }

        byte[] xlsxBytes = mockMvc.perform(get("/api/v1/reports/export?reportType=MONTHLY_ATTENDANCE&format=XLSX&month=" + billingMonth)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        try (Workbook wb = WorkbookFactory.create(new ByteArrayInputStream(xlsxBytes))) {
            Sheet sheet = wb.getSheetAt(0);
            String joinedCells = sheet.getRow(5).getCell(0).getStringCellValue()
                    + "|" + sheet.getRow(6).getCell(0).getStringCellValue()
                    + "|" + sheet.getRow(7).getCell(0).getStringCellValue();
            assertThat(joinedCells).contains("'=cmd|' /C calc'!A0");
        }

        String csvOut = new String(
                mockMvc.perform(get("/api/v1/reports/export?reportType=MONTHLY_ATTENDANCE&format=CSV&month=" + billingMonth)
                                .header("Authorization", "Bearer " + adminToken))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsByteArray(),
                StandardCharsets.UTF_8
        );
        assertThat(csvOut).contains("'=cmd|' /C calc'!A0");

        // 5. Async / Point-in-Time Snapshot Export Job: queue FINANCE PDF snapshot, then mutate payment, verify snapshot unchanged
        MvcResult jobRes = mockMvc.perform(post("/api/v1/reports/jobs")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "reportType": "FINANCE",
                                  "exportFormat": "XLSX",
                                  "fromDate": "%s",
                                  "toDate": "%s",
                                  "runSynchronously": true
                                }
                                """.formatted(today.minusDays(1), today.plusDays(1))))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.rowCount").value(1))
                .andReturn();
        String jobId = objectMapper.readTree(jobRes.getResponse().getContentAsString()).get("id").asText();

        // Concurrent mutation AFTER job queued: pay remaining 1500.00 -> live finance balance becomes 0,
        // while previously captured snapshot artifact preserves the exact point-in-time balance 1500.00!
        mockMvc.perform(post("/api/v1/fees/payments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "studentId": "%s",
                                  "amount": 1500.00,
                                  "paymentMethod": "CASH"
                                }
                                """.formatted(s1Assigned)))
                .andExpect(status().isCreated());

        byte[] snapshotXlsx = mockMvc.perform(get("/api/v1/reports/jobs/" + jobId + "/download")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        try (Workbook wb = WorkbookFactory.create(new ByteArrayInputStream(snapshotXlsx))) {
            Sheet sheet = wb.getSheetAt(0);
            // Balance column (index 10) at point-in-time snapshot = 1500.00
            assertThat(sheet.getRow(6).getCell(10).getNumericCellValue()).isEqualTo(1500.00);
        }

        // 6. Tutor Permission Boundaries & Tenant Isolation
        mockMvc.perform(get("/api/v1/reports/finance").header("Authorization", "Bearer " + tutorToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/reports/centre").header("Authorization", "Bearer " + tutorToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/reports/attendance/daily?scope=ALL").header("Authorization", "Bearer " + tutorToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/reports/attendance/daily?batchId=" + batchUnassigned).header("Authorization", "Bearer " + tutorToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/reports/students/" + s3Unassigned).header("Authorization", "Bearer " + tutorToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/reports/jobs")
                        .header("Authorization", "Bearer " + tutorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reportType\":\"FINANCE\",\"exportFormat\":\"PDF\"}"))
                .andExpect(status().isForbidden());

        // Assigned tutor succeeds cleanly on assigned scope & assigned student
        mockMvc.perform(get("/api/v1/reports/attendance/daily?date=" + today)
                        .header("Authorization", "Bearer " + tutorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scope").value("ASSIGNED"))
                .andExpect(jsonPath("$.scheduledSessions").value(1));

        mockMvc.perform(get("/api/v1/reports/students/" + s1Assigned)
                        .header("Authorization", "Bearer " + tutorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attendancePresent").value(1));

        // Cross-tenant access blocked cleanly (404)
        mockMvc.perform(get("/api/v1/reports/jobs/" + jobId + "/download")
                        .header("Authorization", "Bearer " + otherAdminToken))
                .andExpect(status().isNotFound());
    }

    private UUID createCustomInvoice(
            String token, UUID studentId, String issueDate, String dueDate, String desc, String unitAmt
    ) throws Exception {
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
                                """.formatted(studentId, issueDate, dueDate, desc, unitAmt)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID createStudentWithGuardian(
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
                                """.formatted(fullName.replace("\"", "\\\""), admNo, joiningDate, admNo, phone, phone)))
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
        String ip = "10.99." + Math.abs(email.hashCode() % 200) + ".1";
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
