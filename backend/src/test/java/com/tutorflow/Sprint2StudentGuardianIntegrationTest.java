package com.tutorflow;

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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end Sprint 2 integration tests verifying Student & Guardian CRUD, search/filter,
 * many-to-many sibling & multi-guardian links, consent & WhatsApp preferences, archival/rejoin
 * history retention, idempotency, phone validation, and strict cross-tenant isolation.
 */
class Sprint2StudentGuardianIntegrationTest extends AbstractPostgresIntegrationTest {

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
    void supportsSameNameStudentsAdmissionUniquenessIdempotencyAndCrossTenantIsolation() throws Exception {
        String tokenA = registerActivateAndLogin(
                "Sprint2 Centre A", "Owner A", "s2.a@tutorflow.test", "+91 9810000001"
        );
        String tokenB = registerActivateAndLogin(
                "Sprint2 Centre B", "Owner B", "s2.b@tutorflow.test", "+91 9820000002"
        );

        String studentA1Body = """
                {
                  "fullName": "Aarav Sharma",
                  "admissionNumber": "ADM-001",
                  "schoolName": "Delhi Public School",
                  "grade": "Grade 10",
                  "subjects": ["Mathematics", "Physics"],
                  "joiningDate": "2026-11-01",
                  "dateOfBirth": "2011-03-15",
                  "guardians": [
                    {
                      "newGuardian": {
                        "fullName": "Kavita Sharma",
                        "primaryPhone": "+91 9811111111",
                        "whatsappEnabled": true,
                        "consentStatus": "OPTED_IN",
                        "consentSource": "ADMISSION_FORM"
                      },
                      "relationship": "MOTHER",
                      "primaryContact": true
                    }
                  ]
                }
                """;

        // 1. Create first student with Idempotency-Key
        MvcResult createRes = mockMvc.perform(post("/api/v1/students")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "idem-stu-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(studentA1Body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.fullName").value("Aarav Sharma"))
                .andExpect(jsonPath("$.guardians.length()").value(1))
                .andReturn();

        JsonNode studentA1Json = objectMapper.readTree(createRes.getResponse().getContentAsString());
        UUID studentA1Id = UUID.fromString(studentA1Json.get("id").asText());
        UUID guardianA1Id = UUID.fromString(studentA1Json.get("guardians").get(0).get("guardianId").asText());

        // Idempotent retry returns same student without duplicate
        mockMvc.perform(post("/api/v1/students")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "idem-stu-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(studentA1Body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(studentA1Id.toString()));

        // Reusing Idempotency-Key with different payload -> 409 IDEMPOTENCY_CONFLICT
        mockMvc.perform(post("/api/v1/students")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "idem-stu-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Different Student",
                                  "admissionNumber": "ADM-999",
                                  "grade": "Grade 9",
                                  "subjects": ["English"],
                                  "joiningDate": "2026-11-01"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_CONFLICT"));

        // 2. Duplicate admission number inside same centre (case-insensitive) -> 409 CONFLICT
        mockMvc.perform(post("/api/v1/students")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Rohan Verma",
                                  "admissionNumber": "adm-001",
                                  "grade": "Grade 10",
                                  "subjects": ["Chemistry"],
                                  "joiningDate": "2026-11-05"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CONFLICT"));

        // 3. Same-name student ("Aarav Sharma") with distinct admission number in SAME centre -> ALLOWED
        mockMvc.perform(post("/api/v1/students")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Aarav Sharma",
                                  "admissionNumber": "ADM-002",
                                  "schoolName": "St. Xavier",
                                  "grade": "Grade 9",
                                  "subjects": ["Mathematics"],
                                  "joiningDate": "2026-11-06"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.admissionNumber").value("ADM-002"));

        // 4. Same admission number ("ADM-001") in Centre B -> ALLOWED
        MvcResult createBRes = mockMvc.perform(post("/api/v1/students")
                        .header("Authorization", "Bearer " + tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Meera Nair",
                                  "admissionNumber": "ADM-001",
                                  "grade": "Grade 11",
                                  "subjects": ["Biology"],
                                  "joiningDate": "2026-11-02"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.admissionNumber").value("ADM-001"))
                .andReturn();
        UUID studentB1Id = UUID.fromString(
                objectMapper.readTree(createBRes.getResponse().getContentAsString()).get("id").asText()
        );

        // 5. Search & filter (by grade, subject, and query)
        mockMvc.perform(get("/api/v1/students")
                        .queryParam("query", "Aarav")
                        .queryParam("grade", "Grade 10")
                        .queryParam("subject", "Physics")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].admissionNumber").value("ADM-001"));

        // 6. Strict cross-tenant isolation: Centre B cannot read, mutate, archive, or link Centre A records
        mockMvc.perform(get("/api/v1/students/" + studentA1Id)
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/students/" + studentA1Id + "/profile")
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isNotFound());

        mockMvc.perform(patch("/api/v1/students/" + studentA1Id)
                        .header("Authorization", "Bearer " + tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"grade\":\"Grade 12\"}"))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/students/" + studentA1Id + "/archive")
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/guardians/" + guardianA1Id)
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isNotFound());

        // Centre B cannot link Centre A's guardian onto Centre B's student
        mockMvc.perform(post("/api/v1/students/" + studentB1Id + "/guardians")
                        .header("Authorization", "Bearer " + tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "guardianId": "%s",
                                  "relationship": "MOTHER",
                                  "primaryContact": true
                                }
                                """.formatted(guardianA1Id)))
                .andExpect(status().isNotFound());
    }

    @Test
    void handlesSiblingsTwoGuardiansPhoneValidationConsentWithdrawalAndArchiveRejoinHistory() throws Exception {
        String token = registerActivateAndLogin(
                "Family Care Academy", "Owner Family", "s2.family@tutorflow.test", "+91 9830000003"
        );

        // 1. Invalid phone rejected with 400 VALIDATION_ERROR
        mockMvc.perform(post("/api/v1/guardians")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Bad Phone Parent",
                                  "primaryPhone": "12345"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("primaryPhone"));

        // 2. Create Mother (OPTED_IN) and Father (No WhatsApp)
        MvcResult motherRes = mockMvc.perform(post("/api/v1/guardians")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Sunita Rao",
                                  "primaryPhone": "+91 98450-11111",
                                  "secondaryPhone": "+91 98450-22222",
                                  "whatsappEnabled": true,
                                  "consentStatus": "OPTED_IN",
                                  "consentSource": "ADMISSION_FORM"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.consentUpdatedAt").isNotEmpty())
                .andReturn();
        UUID motherId = UUID.fromString(
                objectMapper.readTree(motherRes.getResponse().getContentAsString()).get("id").asText()
        );

        // Duplicate primary phone in same centre rejected
        mockMvc.perform(post("/api/v1/guardians")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Duplicate Phone",
                                  "primaryPhone": "+919845011111"
                                }
                                """))
                .andExpect(status().isConflict());

        MvcResult fatherRes = mockMvc.perform(post("/api/v1/guardians")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Rajesh Rao",
                                  "primaryPhone": "+91 98450-33333",
                                  "whatsappEnabled": false,
                                  "consentStatus": "NOT_ASKED"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.whatsappEnabled").value(false))
                .andReturn();
        UUID fatherId = UUID.fromString(
                objectMapper.readTree(fatherRes.getResponse().getContentAsString()).get("id").asText()
        );

        // 3. Create Sibling 1 linked to Mother (primary) and then link Father (demotes or keeps primary cleanly)
        MvcResult sib1Res = mockMvc.perform(post("/api/v1/students")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Ananya Rao",
                                  "admissionNumber": "RAO-01",
                                  "grade": "Grade 8",
                                  "subjects": ["Science", "Mathematics"],
                                  "joiningDate": "2026-10-01",
                                  "guardians": [
                                    {
                                      "existingGuardianId": "%s",
                                      "relationship": "MOTHER",
                                      "primaryContact": true
                                    }
                                  ]
                                }
                                """.formatted(motherId)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID sib1Id = UUID.fromString(
                objectMapper.readTree(sib1Res.getResponse().getContentAsString()).get("id").asText()
        );

        // Link Father as second guardian on Sibling 1
        mockMvc.perform(post("/api/v1/students/" + sib1Id + "/guardians")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "guardianId": "%s",
                                  "relationship": "FATHER",
                                  "primaryContact": false,
                                  "receivesNotifications": false
                                }
                                """.formatted(fatherId)))
                .andExpect(status().isCreated());

        // Create Sibling 2 also linked to Mother
        MvcResult sib2Res = mockMvc.perform(post("/api/v1/students")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Vivaan Rao",
                                  "admissionNumber": "RAO-02",
                                  "grade": "Grade 6",
                                  "subjects": ["Mathematics"],
                                  "joiningDate": "2026-10-01",
                                  "guardians": [
                                    {
                                      "existingGuardianId": "%s",
                                      "relationship": "MOTHER",
                                      "primaryContact": true
                                    }
                                  ]
                                }
                                """.formatted(motherId)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID sib2Id = UUID.fromString(
                objectMapper.readTree(sib2Res.getResponse().getContentAsString()).get("id").asText()
        );

        // Verify Mother shows 2 linked siblings
        mockMvc.perform(get("/api/v1/guardians/" + motherId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.students.length()").value(2));

        // 4. Phone number change & consent withdrawal propagate across siblings
        mockMvc.perform(patch("/api/v1/guardians/" + motherId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "primaryPhone": "+91 98450-99999",
                                  "consentStatus": "WITHDRAWN",
                                  "consentSource": "WHATSAPP_STOP"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.primaryPhone").value("+91 98450-99999"))
                .andExpect(jsonPath("$.consentStatus").value("WITHDRAWN"))
                .andExpect(jsonPath("$.consentSource").value("WHATSAPP_STOP"));

        mockMvc.perform(get("/api/v1/students/" + sib2Id + "/profile")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.guardians[0].primaryPhone").value("+91 98450-99999"))
                .andExpect(jsonPath("$.guardians[0].consentStatus").value("WITHDRAWN"))
                .andExpect(jsonPath("$.guardians[0].totalLinkedStudents").value(2));

        // 5. Student leaves (deactivate) -> archived -> rejoins while preserving all history & guardian links
        mockMvc.perform(post("/api/v1/students/" + sib1Id + "/deactivate")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Relocated temporarily\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INACTIVE"));

        mockMvc.perform(post("/api/v1/students/" + sib1Id + "/archive")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Completed term\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"))
                .andExpect(jsonPath("$.guardians.length()").value(2));

        // Profile retains guardians and lifecycle history while archived
        MvcResult archivedProfileRes = mockMvc.perform(get("/api/v1/students/" + sib1Id + "/profile")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.student.status").value("ARCHIVED"))
                .andExpect(jsonPath("$.guardians.length()").value(2))
                .andExpect(jsonPath("$.batches.sprintTarget").value("Sprint 3"))
                .andExpect(jsonPath("$.attendance.sprintTarget").value("Sprint 5"))
                .andExpect(jsonPath("$.fees.sprintTarget").value("Sprint 7"))
                .andExpect(jsonPath("$.academics.sprintTarget").value("Sprint 9"))
                .andExpect(jsonPath("$.communications.sprintTarget").value("Sprint 6"))
                .andReturn();
        assertThat(archivedProfileRes.getResponse().getContentAsString())
                .contains("STUDENT_CREATED", "GUARDIAN_LINKED", "STUDENT_DEACTIVATED", "STUDENT_ARCHIVED");

        // Rejoin archived student -> restored to ACTIVE with rejoinedAt & full history intact
        mockMvc.perform(post("/api/v1/students/" + sib1Id + "/rejoin")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejoinDate\":\"2026-12-08\",\"reason\":\"Returned to centre\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.rejoinedAt").isNotEmpty());

        // Unlink Father works without deleting Guardian or Student
        mockMvc.perform(delete("/api/v1/students/" + sib1Id + "/guardians/" + fatherId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/guardians/" + fatherId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.students.length()").value(0));
    }

    private String registerActivateAndLogin(
            String centreName,
            String ownerName,
            String email,
            String phone
    ) throws Exception {
        String ip = "10.88." + Math.abs(email.hashCode() % 200) + ".1";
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

        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "SecretPass123"
                                }
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn();

        return objectMapper.readTree(loginRes.getResponse().getContentAsString()).get("accessToken").asText();
    }
}
