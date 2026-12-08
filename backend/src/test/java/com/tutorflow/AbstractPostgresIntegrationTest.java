package com.tutorflow;

import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Shared PostgreSQL + Flyway Spring Boot integration test base supporting Testcontainers
 * or an explicit external {@code TUTORFLOW_TEST_DB_URL} isolated test database.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class AbstractPostgresIntegrationTest {

    private static PostgreSQLContainer<?> postgresContainer;

    @DynamicPropertySource
    static void registerDatasourceProperties(DynamicPropertyRegistry registry) {
        String externalTestDbUrl = System.getenv("TUTORFLOW_TEST_DB_URL");
        if (externalTestDbUrl != null && !externalTestDbUrl.isBlank()) {
            registry.add("spring.datasource.url", () -> externalTestDbUrl);
            registry.add("spring.datasource.username",
                    () -> System.getenv().getOrDefault("TUTORFLOW_TEST_DB_USER", "tutorflow_test"));
            registry.add("spring.datasource.password",
                    () -> System.getenv().getOrDefault("TUTORFLOW_TEST_DB_PASSWORD", "tutorflow_test_only"));
            return;
        }

        if (postgresContainer == null) {
            postgresContainer = new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("tutorflow_test")
                    .withUsername("tutorflow_test")
                    .withPassword("tutorflow_test_only");
            postgresContainer.start();
        }
        registry.add("spring.datasource.url", postgresContainer::getJdbcUrl);
        registry.add("spring.datasource.username", postgresContainer::getUsername);
        registry.add("spring.datasource.password", postgresContainer::getPassword);
    }
}
