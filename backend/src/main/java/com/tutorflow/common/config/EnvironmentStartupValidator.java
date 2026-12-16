package com.tutorflow.common.config;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Fails fast on startup if required environment variables are missing or if dev/test profiles overlap.
 */
@Component
public class EnvironmentStartupValidator implements InitializingBean {

    private static final int MIN_JWT_SECRET_LENGTH = 32;

    private final Environment environment;
    private final TutorFlowProperties properties;
    private final AuthProperties authProperties;
    private final MailProperties mailProperties;

    public EnvironmentStartupValidator(Environment environment, TutorFlowProperties properties) {
        this(environment, properties, (AuthProperties) null, (MailProperties) null);
    }

    @Autowired
    public EnvironmentStartupValidator(
            Environment environment,
            TutorFlowProperties properties,
            ObjectProvider<AuthProperties> authPropertiesProvider,
            ObjectProvider<MailProperties> mailPropertiesProvider
    ) {
        this(
                environment,
                properties,
                authPropertiesProvider != null ? authPropertiesProvider.getIfAvailable() : null,
                mailPropertiesProvider != null ? mailPropertiesProvider.getIfAvailable() : null
        );
    }

    EnvironmentStartupValidator(
            Environment environment,
            TutorFlowProperties properties,
            AuthProperties authProperties
    ) {
        this(environment, properties, authProperties, null);
    }

    EnvironmentStartupValidator(
            Environment environment,
            TutorFlowProperties properties,
            AuthProperties authProperties,
            MailProperties mailProperties
    ) {
        this.environment = environment;
        this.properties = properties;
        this.authProperties = authProperties;
        this.mailProperties = mailProperties;
    }

    @Override
    public void afterPropertiesSet() {
        Set<String> activeProfiles = Arrays.stream(environment.getActiveProfiles())
                .map(String::toLowerCase)
                .collect(Collectors.toSet());

        if (activeProfiles.contains("dev") && activeProfiles.contains("test")) {
            throw new IllegalStateException(
                    "Invalid profile configuration: 'dev' and 'test' profiles must never be active simultaneously."
            );
        }

        if (properties.startup() != null && properties.startup().failOnMissingEnv()) {
            validateRequiredEnvironment(activeProfiles);
        }
    }

    private void validateRequiredEnvironment(Set<String> activeProfiles) {
        String dbUrl = environment.getProperty("spring.datasource.url");
        if (!StringUtils.hasText(dbUrl)) {
            throw new IllegalStateException("Missing required environment configuration: spring.datasource.url");
        }

        String dbUser = environment.getProperty("spring.datasource.username");
        if (!StringUtils.hasText(dbUser)) {
            throw new IllegalStateException("Missing required environment configuration: spring.datasource.username");
        }

        String jwtSecret = properties.security() != null ? properties.security().jwtSecret() : null;
        if (!StringUtils.hasText(jwtSecret) || jwtSecret.length() < MIN_JWT_SECRET_LENGTH) {
            throw new IllegalStateException(
                    "Invalid configuration: tutorflow.security.jwt-secret must be at least 32 characters."
            );
        }

        if (activeProfiles.contains("prod")
                && (jwtSecret.contains("dev-only") || jwtSecret.contains("replace_with"))) {
            throw new IllegalStateException("Production startup aborted: placeholder JWT secret detected.");
        }

        if (activeProfiles.contains("prod")
                && authProperties != null
                && authProperties.exposeDevTokens()) {
            throw new IllegalStateException("Production startup aborted: expose-dev-tokens must be false in production.");
        }

        if (activeProfiles.contains("prod")) {
            if (properties.cors() != null && properties.cors().allowedOrigins() != null
                    && properties.cors().allowedOrigins().stream().anyMatch("*"::equals)) {
                throw new IllegalStateException("Production startup aborted: wildcard CORS origin '*' is forbidden.");
            }
            String waMode = environment.getProperty("tutorflow.whatsapp.mode", "SANDBOX");
            if ("CLOUD_API".equalsIgnoreCase(waMode)) {
                String appSecret = environment.getProperty("tutorflow.whatsapp.app-secret", "");
                String accessToken = environment.getProperty("tutorflow.whatsapp.access-token", "");
                if (!StringUtils.hasText(appSecret) || appSecret.contains("dev-whatsapp-webhook-secret")
                        || !StringUtils.hasText(accessToken)) {
                    throw new IllegalStateException(
                            "Production startup aborted: CLOUD_API mode requires live TUTORFLOW_WHATSAPP_APP_SECRET and TUTORFLOW_WHATSAPP_ACCESS_TOKEN."
                    );
                }
            }
            if (mailProperties != null && mailProperties.enabled()) {
                String mailHost = environment.getProperty("spring.mail.host", "");
                if (!StringUtils.hasText(mailHost) || mailHost.endsWith(".local")) {
                    throw new IllegalStateException(
                            "Production startup aborted: enabled SMTP mail delivery requires live TUTORFLOW_MAIL_HOST."
                    );
                }
                if (!StringUtils.hasText(mailProperties.fromAddress())
                        || mailProperties.fromAddress().endsWith(".local")) {
                    throw new IllegalStateException(
                            "Production startup aborted: enabled SMTP mail delivery requires non-local TUTORFLOW_MAIL_FROM_ADDRESS."
                    );
                }
            }
        }
    }
}
