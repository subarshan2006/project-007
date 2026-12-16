package com.tutorflow.common.config;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EnvironmentStartupValidatorTest {

    private static final String VALID_SECRET = "0123456789abcdef0123456789abcdef";

    @Test
    void rejectsSimultaneousDevAndTestProfiles() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:postgresql://localhost:5432/tutorflow_dev")
                .withProperty("spring.datasource.username", "tutorflow");
        env.setActiveProfiles("dev", "test");

        EnvironmentStartupValidator validator = new EnvironmentStartupValidator(
                env,
                new TutorFlowProperties(
                        new TutorFlowProperties.Security(VALID_SECRET, 30),
                        new TutorFlowProperties.Cors(List.of("http://localhost:5173")),
                        new TutorFlowProperties.Startup(true)
                )
        );

        assertThatThrownBy(validator::afterPropertiesSet)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("'dev' and 'test'");
    }

    @Test
    void rejectsMissingDatabaseUrlWhenValidationEnabled() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("spring.datasource.username", "tutorflow");
        env.setActiveProfiles("dev");

        EnvironmentStartupValidator validator = new EnvironmentStartupValidator(
                env,
                new TutorFlowProperties(
                        new TutorFlowProperties.Security(VALID_SECRET, 30),
                        new TutorFlowProperties.Cors(List.of("http://localhost:5173")),
                        new TutorFlowProperties.Startup(true)
                )
        );

        assertThatThrownBy(validator::afterPropertiesSet)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("spring.datasource.url");
    }

    @Test
    void rejectsWeakJwtSecret() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:postgresql://localhost:5432/tutorflow_dev")
                .withProperty("spring.datasource.username", "tutorflow");
        env.setActiveProfiles("dev");

        EnvironmentStartupValidator validator = new EnvironmentStartupValidator(
                env,
                new TutorFlowProperties(
                        new TutorFlowProperties.Security("too-short", 30),
                        new TutorFlowProperties.Cors(List.of("http://localhost:5173")),
                        new TutorFlowProperties.Startup(true)
                )
        );

        assertThatThrownBy(validator::afterPropertiesSet)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 characters");
    }

    @Test
    void rejectsPlaceholderSecretInProd() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:postgresql://db:5432/tutorflow")
                .withProperty("spring.datasource.username", "tutorflow");
        env.setActiveProfiles("prod");

        EnvironmentStartupValidator validator = new EnvironmentStartupValidator(
                env,
                new TutorFlowProperties(
                        new TutorFlowProperties.Security("dev-only-local-secret-change-via-env-32-chars", 30),
                        new TutorFlowProperties.Cors(List.of("https://app.tutorflow.app")),
                        new TutorFlowProperties.Startup(true)
                )
        );

        assertThatThrownBy(validator::afterPropertiesSet)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("placeholder");
    }

    @Test
    void rejectsExposeDevTokensInProd() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:postgresql://db:5432/tutorflow")
                .withProperty("spring.datasource.username", "tutorflow");
        env.setActiveProfiles("prod");

        EnvironmentStartupValidator validator = new EnvironmentStartupValidator(
                env,
                new TutorFlowProperties(
                        new TutorFlowProperties.Security(VALID_SECRET, 30),
                        new TutorFlowProperties.Cors(List.of("https://app.tutorflow.app")),
                        new TutorFlowProperties.Startup(true)
                ),
                new AuthProperties(7, 24, 30, true, null)
        );

        assertThatThrownBy(validator::afterPropertiesSet)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("expose-dev-tokens");
    }

    @Test
    void acceptsValidDevConfiguration() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:postgresql://localhost:5432/tutorflow_dev")
                .withProperty("spring.datasource.username", "tutorflow");
        env.setActiveProfiles("dev");

        EnvironmentStartupValidator validator = new EnvironmentStartupValidator(
                env,
                new TutorFlowProperties(
                        new TutorFlowProperties.Security(VALID_SECRET, 30),
                        new TutorFlowProperties.Cors(List.of("http://localhost:5173")),
                        new TutorFlowProperties.Startup(true)
                )
        );

        assertThatCode(validator::afterPropertiesSet).doesNotThrowAnyException();
    }

    @Test
    void rejectsWildcardCorsOriginInProd() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:postgresql://db:5432/tutorflow")
                .withProperty("spring.datasource.username", "tutorflow");
        env.setActiveProfiles("prod");

        EnvironmentStartupValidator validator = new EnvironmentStartupValidator(
                env,
                new TutorFlowProperties(
                        new TutorFlowProperties.Security(VALID_SECRET, 30),
                        new TutorFlowProperties.Cors(List.of("*")),
                        new TutorFlowProperties.Startup(true)
                )
        );

        assertThatThrownBy(validator::afterPropertiesSet)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("wildcard CORS");
    }

    @Test
    void rejectsPlaceholderWhatsappConfigInCloudApiProd() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:postgresql://db:5432/tutorflow")
                .withProperty("spring.datasource.username", "tutorflow")
                .withProperty("tutorflow.whatsapp.mode", "CLOUD_API")
                .withProperty("tutorflow.whatsapp.app-secret", "dev-whatsapp-webhook-secret")
                .withProperty("tutorflow.whatsapp.access-token", "");
        env.setActiveProfiles("prod");

        EnvironmentStartupValidator validator = new EnvironmentStartupValidator(
                env,
                new TutorFlowProperties(
                        new TutorFlowProperties.Security(VALID_SECRET, 30),
                        new TutorFlowProperties.Cors(List.of("https://app.tutorflow.app")),
                        new TutorFlowProperties.Startup(true)
                )
        );

        assertThatThrownBy(validator::afterPropertiesSet)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CLOUD_API");
    }

    @Test
    void rejectsMissingMailHostWhenMailEnabledInProd() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:postgresql://db:5432/tutorflow")
                .withProperty("spring.datasource.username", "tutorflow")
                .withProperty("spring.mail.host", "");
        env.setActiveProfiles("prod");

        EnvironmentStartupValidator validator = new EnvironmentStartupValidator(
                env,
                new TutorFlowProperties(
                        new TutorFlowProperties.Security(VALID_SECRET, 30),
                        new TutorFlowProperties.Cors(List.of("https://app.tutorflow.app")),
                        new TutorFlowProperties.Startup(true)
                ),
                new AuthProperties(7, 24, 30, false, null),
                new MailProperties(true, "noreply@tutorflow.app", "TutorFlow", "https://app.tutorflow.app")
        );

        assertThatThrownBy(validator::afterPropertiesSet)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("TUTORFLOW_MAIL_HOST");
    }

    @Test
    void acceptsValidMailConfigInProd() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:postgresql://db:5432/tutorflow")
                .withProperty("spring.datasource.username", "tutorflow")
                .withProperty("spring.mail.host", "smtp.sendgrid.net");
        env.setActiveProfiles("prod");

        EnvironmentStartupValidator validator = new EnvironmentStartupValidator(
                env,
                new TutorFlowProperties(
                        new TutorFlowProperties.Security(VALID_SECRET, 30),
                        new TutorFlowProperties.Cors(List.of("https://app.tutorflow.app")),
                        new TutorFlowProperties.Startup(true)
                ),
                new AuthProperties(7, 24, 30, false, null),
                new MailProperties(true, "noreply@tutorflow.app", "TutorFlow", "https://app.tutorflow.app")
        );

        assertThatCode(validator::afterPropertiesSet).doesNotThrowAnyException();
    }
}
