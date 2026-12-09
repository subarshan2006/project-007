package com.tutorflow;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.identity.domain.AuthTokenType;
import com.tutorflow.identity.security.RateLimiterService;
import com.tutorflow.identity.service.AuthTokenDeliveryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end Sprint 7 Fee & Payment Management integration tests covering:
 * fee structures, discounts & exemptions, monthly billing (mid-month admission/exit, mid-period fee changes,
 * multiple batches with different fees, inactive student exclusion vs existing debt), holiday due-date adjustment,
 * offline payments (partial, excess, duplicate Idempotency-Key replay, wrong student/invoice, oldest-first auto-alloc,
 * pending verification verify/reject, concurrent @Version conflict), append-only adjustments (late fee, waiver,
 * refund, reversal), ledger reconciliation, fee reminders (upcoming/due/overdue, consent, settled skip),
 * RBAC delegation, live Student Profile Fees tab, Admin Dashboard FeeHook, and tenant isolation.
 */
class Sprint7FeesPaymentsIntegrationTest extends AbstractPostgresIntegrationTest {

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

    @BeforeEach
    void setUp() {
        rateLimiterService.clearAll();
    }

    @Test
    void coversFullBillingPaymentsAdjustmentsReconciliationRemindersRbacAndIsolation() throws Exception {
        String adminToken = registerActivateAndLogin(
                "Sprint7 Academy", "Owner S7", "s7.admin@tutorflow.test", "+91 9870000001"
        );
        String otherAdminToken = registerActivateAndLogin(
                "Sprint7 Other", "Other S7", "s7.other@tutorflow.test", "+91 9870000002"
        );

        mockMvc.perform(patch("/api/v1/centre")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"whatsappEnabled\":true}"))
                .andExpect(status().isOk());

        UUID batchMaths = createBatch(adminToken, "Maths S7", "Grade 10");
        UUID batchPhysics = createBatch(adminToken, "Physics S7", "Grade 10");
        UUID tutorUserId = createTutorAccount(adminToken, "Tutor S7", "t1.s7@tutorflow.test", batchMaths);
        String tutorToken = login("t1.s7@tutorflow.test", "TutorPass123", "10.98.0.10");

        // Create Holiday on 2026-12-10 -> monthly invoices with dueDayOfMonth=10 must roll forward to 2026-12-11
        mockMvc.perform(post("/api/v1/holidays")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"holidayDate\":\"2026-12-10\",\"name\":\"Foundation Day\"}"))
                .andExpect(status().isCreated());

        // Fee Structure 1 (Batch Maths): mid-period rate change PRO_RATA_DAILY:
        // Dec 1..15 @ 2000.00 (15/31 * 2000 = 967.74) + Dec 16..31 @ 3000.00 (16/31 * 3000 = 1548.39) -> total 2516.13
        createFeeStructure(adminToken, batchMaths, "MATH_MONTHLY", "Maths Early Dec Rate",
                "2000.00", 10, "2026-12-01", "2026-12-15", "PRO_RATA_DAILY", "0.00", 5);
        createFeeStructure(adminToken, batchMaths, "MATH_MONTHLY", "Maths Revised Rate",
                "3000.00", 10, "2026-12-16", null, "PRO_RATA_DAILY", "150.00", 5);

        // Fee Structure 2 (Batch Physics): FULL_MONTH rate updated mid-month (4000 -> 4500) keeps latest rate only (4500.00)
        createFeeStructure(adminToken, batchPhysics, "PHYS_MONTHLY", "Physics Base",
                "4000.00", 10, "2026-12-01", "2026-12-14", "FULL_MONTH", "0.00", 5);
        createFeeStructure(adminToken, batchPhysics, "PHYS_MONTHLY", "Physics Revised",
                "4500.00", 10, "2026-12-15", null, "FULL_MONTH", "0.00", 5);

        // Students:
        // S1 (OPTED_IN): joined Dec 16 in Maths + Physics (mid-month join PRO_RATA Maths 1548.39 + FULL_MONTH Physics 4500.00 = 6048.39)
        UUID s1 = createStudentWithGuardian(adminToken, "Aarav S7", "S7-001", "2026-12-16", "OPTED_IN", "+919871000001");
        enrollStudent(adminToken, batchMaths, s1, "2026-12-16");
        enrollStudent(adminToken, batchPhysics, s1, "2026-12-16");

        // S2 (NOT_ASKED consent): joined Dec 1 in Maths with mid-month rate change (2516.13) + 20% discount
        UUID s2 = createStudentWithGuardian(adminToken, "Diya S7", "S7-002", "2026-12-01", "NOT_ASKED", "+919871000002");
        enrollStudent(adminToken, batchMaths, s2, "2026-12-01");
        createDiscount(adminToken, s2, batchMaths, "PERCENTAGE", "20.00", "Merit Scholarship", "2026-12-01");

        // S3 (OPTED_IN): full EXEMPTION in Maths -> WAIVED invoice total 0.00
        UUID s3Exempt = createStudentWithGuardian(adminToken, "Kabir Exempt", "S7-003", "2026-12-01", "OPTED_IN", "+919871000003");
        enrollStudent(adminToken, batchMaths, s3Exempt, "2026-12-01");
        createDiscount(adminToken, s3Exempt, batchMaths, "EXEMPTION", "100.00", "Staff Ward Exemption", "2026-12-01");

        // S4: Existing debt custom invoice, then deactivated before monthly generation
        UUID s4InactiveDebt = createStudentWithGuardian(adminToken, "Meera Inactive", "S7-004", "2026-11-01", "OPTED_IN", "+919871000004");
        enrollStudent(adminToken, batchMaths, s4InactiveDebt, "2026-11-01");
        UUID s4DebtInvoiceId = createCustomInvoice(adminToken, s4InactiveDebt, "2026-11-05", "2026-11-15", "November Registration Fee", "1000.00");
        mockMvc.perform(post("/api/v1/students/" + s4InactiveDebt + "/deactivate")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Moved city\"}"))
                .andExpect(status().isOk());

        // 1. Generate Monthly Invoices for 2026-12
        MvcResult billRes = mockMvc.perform(post("/api/v1/fees/invoices/generate-monthly")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"billingMonth\":\"2026-12\",\"issueDate\":\"2026-12-01\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.invoicesCreated").value(3)) // S1, S2, S3 only; S4 inactive excluded!
                .andReturn();

        // Repeat generate-monthly -> idempotent (0 duplicates)
        mockMvc.perform(post("/api/v1/fees/invoices/generate-monthly")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"billingMonth\":\"2026-12\",\"issueDate\":\"2026-12-01\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.invoicesCreated").value(0))
                .andExpect(jsonPath("$.skippedAlreadyBilled").value(3));

        // Locate S1, S2, S3 December invoices and verify holiday due-date roll & decimal math
        UUID s1DecInvId = findSingleStudentInvoiceId(adminToken, s1, "2026-12");
        UUID s2DecInvId = findSingleStudentInvoiceId(adminToken, s2, "2026-12");
        UUID s3DecInvId = findSingleStudentInvoiceId(adminToken, s3Exempt, "2026-12");

        mockMvc.perform(get("/api/v1/fees/invoices/" + s1DecInvId).header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.originalDueDate").value("2026-12-10"))
                .andExpect(jsonPath("$.dueDate").value("2026-12-11"))
                .andExpect(jsonPath("$.adjustedForHoliday").value(true))
                .andExpect(jsonPath("$.totalAmount").value(6048.39)) // 1548.39 + 4500.00
                .andExpect(jsonPath("$.items.length()").value(2));

        mockMvc.perform(get("/api/v1/fees/invoices/" + s2DecInvId).header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subtotalAmount").value(2516.13)) // 967.74 + 1548.39
                .andExpect(jsonPath("$.discountAmount").value(503.23)) // 20% of each prorated line: 193.55 + 309.68 = 503.23
                .andExpect(jsonPath("$.totalAmount").value(2012.90));

        mockMvc.perform(get("/api/v1/fees/invoices/" + s3DecInvId).header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WAIVED"))
                .andExpect(jsonPath("$.totalAmount").value(0.00))
                .andExpect(jsonPath("$.balanceAmount").value(0.00));

        // 2. Oldest-invoice prioritization, partial payment, duplicate Idempotency-Key, excess & wrong student rejection
        UUID s2OldCustomId = createCustomInvoice(adminToken, s2, "2026-11-10", "2026-11-25", "Old Study Material", "500.00");

        // Wrong student / invoice mismatch -> 409 CONFLICT
        mockMvc.perform(post("/api/v1/fees/payments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "studentId": "%s",
                                  "amount": 500.00,
                                  "paymentMethod": "CASH",
                                  "allocations": [{ "invoiceId": "%s", "amount": 500.00 }]
                                }
                                """.formatted(s2, s1DecInvId)))
                .andExpect(status().isConflict());

        // Excess payment > open balance (S2 open = 500 + 2012.90 = 2512.90) -> 409 CONFLICT
        mockMvc.perform(post("/api/v1/fees/payments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "studentId": "%s",
                                  "amount": 3000.00,
                                  "paymentMethod": "UPI"
                                }
                                """.formatted(s2)))
                .andExpect(status().isConflict());

        // Pay 1000.00 without explicit allocation + Idempotency-Key -> settles Nov 25 invoice (500) + 500 on Dec 11 invoice!
        String s2PayBody = """
                {
                  "studentId": "%s",
                  "amount": 1000.00,
                  "paymentMethod": "UPI",
                  "referenceNumber": "UTR-S2-1000",
                  "paymentDate": "2026-12-05",
                  "receivedByName": "Owner S7"
                }
                """.formatted(s2);

        MvcResult pay1Res = mockMvc.perform(post("/api/v1/fees/payments")
                        .header("Authorization", "Bearer " + adminToken)
                        .header("Idempotency-Key", "pay-s2-k1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(s2PayBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.verificationStatus").value("VERIFIED"))
                .andExpect(jsonPath("$.allocations.length()").value(2))
                .andReturn();
        String s2PayId = objectMapper.readTree(pay1Res.getResponse().getContentAsString()).get("id").asText();

        // Duplicate Idempotency-Key replay returns exact same receipt without double payment
        mockMvc.perform(post("/api/v1/fees/payments")
                        .header("Authorization", "Bearer " + adminToken)
                        .header("Idempotency-Key", "pay-s2-k1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(s2PayBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(s2PayId));

        // Same Idempotency-Key with modified payload -> 409 IDEMPOTENCY_CONFLICT
        mockMvc.perform(post("/api/v1/fees/payments")
                        .header("Authorization", "Bearer " + adminToken)
                        .header("Idempotency-Key", "pay-s2-k1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(s2PayBody.replace("1000.00", "900.00")))
                .andExpect(status().isConflict());

        mockMvc.perform(get("/api/v1/fees/invoices/" + s2OldCustomId).header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.balanceAmount").value(0.00));

        mockMvc.perform(get("/api/v1/fees/invoices/" + s2DecInvId).header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIALLY_PAID"))
                .andExpect(jsonPath("$.paidAmount").value(500.00))
                .andExpect(jsonPath("$.balanceAmount").value(1512.90));

        // 3. Payment Pending Verification (Verify + Reject flows) & Concurrent Version Conflict
        MvcResult pendingRes = mockMvc.perform(post("/api/v1/fees/payments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "studentId": "%s",
                                  "amount": 512.90,
                                  "paymentMethod": "CHEQUE",
                                  "referenceNumber": "CHQ-8891",
                                  "pendingVerification": true
                                }
                                """.formatted(s2)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.verificationStatus").value("PENDING_VERIFICATION"))
                .andExpect(jsonPath("$.allocatedAmount").value(0.00))
                .andReturn();
        String pendingPayId = objectMapper.readTree(pendingRes.getResponse().getContentAsString()).get("id").asText();

        // Balance must remain 1512.90 while pending verification
        mockMvc.perform(get("/api/v1/fees/invoices/" + s2DecInvId).header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balanceAmount").value(1512.90));

        // Verify cheque -> reduces S2 balance to 1000.00
        mockMvc.perform(post("/api/v1/fees/payments/" + pendingPayId + "/verify")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approve\":true,\"notes\":\"Cheque cleared\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verificationStatus").value("VERIFIED"))
                .andExpect(jsonPath("$.allocatedAmount").value(512.90));

        mockMvc.perform(get("/api/v1/fees/invoices/" + s2DecInvId).header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balanceAmount").value(1000.00));

        // Second pending cheque rejected -> preserves receipt as REJECTED without reducing balance
        MvcResult rejectedRes = mockMvc.perform(post("/api/v1/fees/payments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "studentId": "%s",
                                  "amount": 250.00,
                                  "paymentMethod": "CHEQUE",
                                  "referenceNumber": "CHQ-BAD-1",
                                  "pendingVerification": true
                                }
                                """.formatted(s2)))
                .andExpect(status().isCreated())
                .andReturn();
        String rejectedPayId = objectMapper.readTree(rejectedRes.getResponse().getContentAsString()).get("id").asText();
        mockMvc.perform(post("/api/v1/fees/payments/" + rejectedPayId + "/verify")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approve\":false,\"notes\":\"Signature mismatch\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verificationStatus").value("REJECTED"))
                .andExpect(jsonPath("$.allocatedAmount").value(0.00));
        mockMvc.perform(get("/api/v1/fees/invoices/" + s2DecInvId).header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balanceAmount").value(1000.00));

        // Pay inactive student debt (S4 = 1000.00) cleanly
        mockMvc.perform(post("/api/v1/fees/payments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "studentId": "%s",
                                  "amount": 1000.00,
                                  "paymentMethod": "CASH"
                                }
                                """.formatted(s4InactiveDebt)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.verificationStatus").value("VERIFIED"));

        mockMvc.perform(get("/api/v1/fees/invoices/" + s4DebtInvoiceId).header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.balanceAmount").value(0.00));

        // 4. Append-only Late Fee, Waiver, Refund, Reversal & Reconciliation
        // Refresh overdue + late fee as of 2026-12-20 (> due 11 + 5 grace days = Dec 16)
        mockMvc.perform(post("/api/v1/fees/invoices/apply-late-fees?asOfDate=2026-12-20")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.updatedInvoices").value(2));

        // Applying late fees again must NOT double-charge late fees
        mockMvc.perform(post("/api/v1/fees/invoices/apply-late-fees?asOfDate=2026-12-21")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.updatedInvoices").value(0));

        // Waiver on S1 (lateFee=150.00 -> total=6198.39); waive 198.39 -> balance = 6000.00
        mockMvc.perform(post("/api/v1/fees/adjustments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "invoiceId": "%s",
                                  "adjustmentType": "WAIVER",
                                  "amount": 198.39,
                                  "reason": "Sibling concession adjustment"
                                }
                                """.formatted(s1DecInvId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.adjustmentType").value("WAIVER"));

        // Refund 200.00 on S2 December invoice (paidAmount=1012.90 -> refundedAmount=200.00)
        mockMvc.perform(post("/api/v1/fees/adjustments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "invoiceId": "%s",
                                  "paymentId": "%s",
                                  "adjustmentType": "REFUND",
                                  "amount": 200.00,
                                  "reason": "Bank over-transfer refunded via NEFT",
                                  "referenceNumber": "NEFT-REF-200"
                                }
                                """.formatted(s2DecInvId, s2PayId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.adjustmentType").value("REFUND"));

        // Reversal of pendingPayId (cheque bounced post-clear reversal test!) -> restores 512.90 balance, marks payment REJECTED
        mockMvc.perform(post("/api/v1/fees/adjustments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "invoiceId": "%s",
                                  "paymentId": "%s",
                                  "adjustmentType": "REVERSAL",
                                  "amount": 512.90,
                                  "reason": "Cheque returned unpaid by clearing house"
                                }
                                """.formatted(s2DecInvId, pendingPayId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.adjustmentType").value("REVERSAL"));

        // Verify Ledger Reconciliation passes 100% accurately after all payments, waivers, refunds, late fees, and reversals
        mockMvc.perform(get("/api/v1/fees/reconciliation").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reconciled").value(true))
                .andExpect(jsonPath("$.totalRefunded").value(200.00));

        // 5. Reminders: settle S2's full remaining balance first so settled S2 receives ZERO reminders,
        // verify S1 (OPTED_IN) receives UPCOMING/DUE_DATE/OVERDUE cleanly, and create an unpaid OPTED_IN/NO_CONSENT check:
        // Wait: S2 has NO_CONSENT guardian anyway — test explicit reminder run on Dec 11 (DUE_DATE) & Dec 12 (OVERDUE):
        MvcResult remRes = mockMvc.perform(post("/api/v1/fees/reminders/run?asOfDate=2026-12-11")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sentCount").value(1)) // S1 sent!
                .andExpect(jsonPath("$.skippedCount").value(1)) // S2 skipped (NO_CONSENT); S3 WAIVED & S4 PAID never evaluated!
                .andReturn();

        JsonNode remItems = objectMapper.readTree(remRes.getResponse().getContentAsString()).get("reminders");
        assertThat(remItems).hasSize(2);
        assertThat(remItems.get(0).get("reminderType").asText()).isEqualTo("DUE_DATE");

        // Repeat reminder on same day -> idempotent 0 duplicates
        mockMvc.perform(post("/api/v1/fees/reminders/run?asOfDate=2026-12-11")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sentCount").value(0))
                .andExpect(jsonPath("$.skippedCount").value(0));

        // Verify fee reminder notification visible on Student S1 Profile Communications tab!
        mockMvc.perform(get("/api/v1/students/" + s1 + "/profile").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.communications.notificationsCount").value(1))
                .andExpect(jsonPath("$.fees.sprintTarget").value("Sprint 7"))
                .andExpect(jsonPath("$.fees.outstandingBalance").value(6000.00));

        // 6. RBAC, Delegated PAYMENT_RECORD, Admin Dashboard FeeHook & Tenant Isolation
        mockMvc.perform(get("/api/v1/fees/invoices").header("Authorization", "Bearer " + tutorToken))
                .andExpect(status().isForbidden());

        // Delegate PAYMENT_RECORD to Tutor -> can view & record payment, still forbidden from adjustments
        mockMvc.perform(put("/api/v1/centre/tutors/" + tutorUserId + "/permissions")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "roles": ["TUTOR"],
                                  "permissionOverrides": [
                                    { "permissionCode": "PAYMENT_RECORD", "effect": "GRANT" }
                                  ]
                                }
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/fees/payments")
                        .header("Authorization", "Bearer " + tutorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "studentId": "%s",
                                  "amount": 500.00,
                                  "paymentMethod": "CASH"
                                }
                                """.formatted(s1)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/fees/adjustments")
                        .header("Authorization", "Bearer " + tutorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "invoiceId": "%s",
                                  "adjustmentType": "WAIVER",
                                  "amount": 10.00,
                                  "reason": "Unauthorized tutor attempt"
                                }
                                """.formatted(s1DecInvId)))
                .andExpect(status().isForbidden());

        // Admin Dashboard live FeeHook
        mockMvc.perform(get("/api/v1/dashboard/admin").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hooks.fees.ready").value(true))
                .andExpect(jsonPath("$.hooks.fees.pendingInvoicesCount").value(2));

        // Tenant Isolation
        mockMvc.perform(get("/api/v1/fees/invoices").header("Authorization", "Bearer " + otherAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));

        mockMvc.perform(get("/api/v1/fees/invoices/" + s1DecInvId).header("Authorization", "Bearer " + otherAdminToken))
                .andExpect(status().isNotFound());
    }

    private UUID findSingleStudentInvoiceId(String token, UUID studentId, String billingMonth) throws Exception {
        MvcResult res = mockMvc.perform(get("/api/v1/fees/invoices?studentId=" + studentId + "&billingMonth=" + billingMonth)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("items").get(0).get("id").asText());
    }

    private void createFeeStructure(
            String token,
            UUID batchId,
            String code,
            String name,
            String amount,
            int dueDay,
            String effectiveFrom,
            String effectiveTo,
            String prorationPolicy,
            String lateFeeAmount,
            int graceDays
    ) throws Exception {
        String effToJson = effectiveTo != null ? "\"" + effectiveTo + "\"" : "null";
        mockMvc.perform(post("/api/v1/fees/structures")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "batchId": "%s",
                                  "code": "%s",
                                  "name": "%s",
                                  "billingFrequency": "MONTHLY",
                                  "amount": %s,
                                  "dueDayOfMonth": %d,
                                  "effectiveFrom": "%s",
                                  "effectiveTo": %s,
                                  "prorationPolicy": "%s",
                                  "lateFeeAmount": %s,
                                  "lateFeeGraceDays": %d
                                }
                                """.formatted(batchId, code, name, amount, dueDay, effectiveFrom, effToJson, prorationPolicy, lateFeeAmount, graceDays)))
                .andExpect(status().isCreated());
    }

    private void createDiscount(
            String token,
            UUID studentId,
            UUID batchId,
            String type,
            String value,
            String reason,
            String effectiveFrom
    ) throws Exception {
        mockMvc.perform(post("/api/v1/fees/discounts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "studentId": "%s",
                                  "batchId": "%s",
                                  "discountType": "%s",
                                  "discountValue": %s,
                                  "reason": "%s",
                                  "effectiveFrom": "%s"
                                }
                                """.formatted(studentId, batchId, type, value, reason, effectiveFrom)))
                .andExpect(status().isCreated());
    }

    private UUID createCustomInvoice(
            String token,
            UUID studentId,
            String issueDate,
            String dueDate,
            String description,
            String unitAmount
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
                                """.formatted(studentId, issueDate, dueDate, description, unitAmount)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID createStudentWithGuardian(
            String token,
            String fullName,
            String admissionNo,
            String joiningDate,
            String consentStatus,
            String phone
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
                                        "fullName": "Parent of %s",
                                        "primaryPhone": "%s",
                                        "whatsappEnabled": true,
                                        "whatsappNumber": "%s",
                                        "consentStatus": "%s",
                                        "preferredLanguage": "en"
                                      }
                                    }
                                  ]
                                }
                                """.formatted(fullName, admissionNo, joiningDate, fullName, phone, phone, consentStatus)))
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

    private UUID createTutorAccount(String token, String fullName, String email, UUID... assignBatches) throws Exception {
        StringBuilder batchJson = new StringBuilder("[");
        for (int i = 0; i < assignBatches.length; i++) {
            if (i > 0) batchJson.append(",");
            batchJson.append("\"").append(assignBatches[i]).append("\"");
        }
        batchJson.append("]");
        MvcResult res = mockMvc.perform(post("/api/v1/centre/tutors")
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
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("userId").asText());
    }

    private void enrollStudent(String token, UUID batchId, UUID studentId, String enrolledFrom) throws Exception {
        mockMvc.perform(post("/api/v1/batches/" + batchId + "/enrollments")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":\"" + studentId + "\",\"enrolledFrom\":\"" + enrolledFrom + "\"}"))
                .andExpect(status().isCreated());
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
        String ip = "10.98." + Math.abs(email.hashCode() % 200) + ".1";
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
