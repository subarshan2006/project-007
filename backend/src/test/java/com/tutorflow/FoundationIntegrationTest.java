package com.tutorflow;

import java.util.List;

import com.tutorflow.identity.domain.PermissionCode;
import com.tutorflow.identity.domain.Role;
import com.tutorflow.identity.repository.PermissionRepository;
import com.tutorflow.identity.repository.RoleRepository;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies Sprint 0 foundation acceptance criteria against real PostgreSQL + Flyway:
 * migrations, seeded RBAC roles/permissions, health & OpenAPI docs, and fail-closed security.
 */
class FoundationIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private Flyway flyway;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private PermissionRepository permissionRepository;

    @Test
    void flywayMigrationsAreIdempotentAndSeedAllPermissions() {
        // Re-running migrate must be a clean no-op (verifies migration rerun edge case)
        assertThat(flyway.migrate().migrationsExecuted).isZero();

        Role adminRole = roleRepository.findByCode("CENTRE_ADMIN").orElseThrow();
        Role tutorRole = roleRepository.findByCode("TUTOR").orElseThrow();

        assertThat(adminRole.getName()).contains("Admin");
        assertThat(tutorRole.getName()).isEqualTo("Tutor");

        List<String> seededCodes = permissionRepository.findAll().stream()
                .map(p -> p.getCode())
                .toList();
        for (PermissionCode expected : PermissionCode.values()) {
            assertThat(seededCodes).contains(expected.name());
        }
    }

    @Test
    void systemHealthAndOpenApiAreAvailableWithCorrelationId() throws Exception {
        mockMvc.perform(get("/api/v1/system/health"))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Request-Id"))
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.service").value("tutorflow-backend"));

        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("TutorFlow API"))
                .andExpect(jsonPath("$.paths['/api/v1/auth/register-centre']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/auth/login']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/centre']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/centre/audit-logs']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/students']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/guardians']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/batches']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/class-sessions']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/holidays']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/tutors']").exists());
    }

    @Test
    void unauthenticatedRequestsToProtectedEndpointsReturnProblemDetail401() throws Exception {
        mockMvc.perform(get("/api/v1/students"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().exists("X-Request-Id"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));
    }
}
