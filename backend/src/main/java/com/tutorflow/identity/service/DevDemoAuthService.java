package com.tutorflow.identity.service;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.identity.domain.MembershipStatus;
import com.tutorflow.identity.domain.TenantMembership;
import com.tutorflow.identity.domain.User;
import com.tutorflow.identity.repository.TenantMembershipRepository;
import com.tutorflow.identity.repository.UserRepository;
import com.tutorflow.identity.security.AuthenticatedPrincipal;
import com.tutorflow.identity.security.RateLimiterService;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Local development-only helper that idempotently provisions an active demo tuition centre
 * and issues real JWT sessions for instant demo login. Never registered in test or prod profiles.
 */
@Service
@Profile("dev")
public class DevDemoAuthService {

    public static final String DEMO_CENTRE_CODE = "demo-academy";
    public static final String DEMO_CENTRE_NAME = "Apex Demo Academy";
    public static final String DEMO_ADMIN_EMAIL = "demo.admin@tutorflow.local";
    public static final String DEMO_TUTOR_EMAIL = "demo.tutor@tutorflow.local";
    private static final String DEMO_PASSWORD = "DemoUser123!";
    private static final String SEED_IP = "127.0.0.1";

    private final AuthService authService;
    private final TutorAccountService tutorAccountService;
    private final TenantService tenantService;
    private final UserRepository userRepository;
    private final TenantMembershipRepository membershipRepository;
    private final RateLimiterService rateLimiterService;

    public DevDemoAuthService(
            AuthService authService,
            TutorAccountService tutorAccountService,
            TenantService tenantService,
            UserRepository userRepository,
            TenantMembershipRepository membershipRepository,
            RateLimiterService rateLimiterService
    ) {
        this.authService = authService;
        this.tutorAccountService = tutorAccountService;
        this.tenantService = tenantService;
        this.userRepository = userRepository;
        this.membershipRepository = membershipRepository;
        this.rateLimiterService = rateLimiterService;
    }

    public enum DemoRole {
        ADMIN,
        TUTOR
    }

    public synchronized DemoAccounts ensureDemoAccountsExist() {
        User adminUser = userRepository.findByEmailIgnoreCase(DEMO_ADMIN_EMAIL).orElse(null);
        if (adminUser == null) {
            AuthService.CentreRegistrationResponse registration = authService.registerCentre(
                    new AuthService.RegisterCentreCommand(
                            DEMO_CENTRE_NAME,
                            DEMO_CENTRE_CODE,
                            "Meera Sharma (Demo)",
                            DEMO_ADMIN_EMAIL,
                            "+91 9876543210",
                            "42 MG Road, Bengaluru",
                            DEMO_PASSWORD,
                            "Asia/Kolkata",
                            "INR"
                    ),
                    SEED_IP
            );
            String token = registration.devActivationToken();
            if (!StringUtils.hasText(token)) {
                throw new IllegalStateException(
                        "Dev demo setup requires tutorflow.auth.expose-dev-tokens=true in dev profile."
                );
            }
            authService.activateAccount(token, SEED_IP);
            rateLimiterService.reset("register:ip:" + SEED_IP);
            rateLimiterService.reset("activate:ip:" + SEED_IP);
            adminUser = userRepository.findByEmailIgnoreCase(DEMO_ADMIN_EMAIL)
                    .orElseThrow(() -> new IllegalStateException("Demo admin account could not be loaded."));
        }

        UUID adminUserId = adminUser.getId();
        TenantMembership adminMembership = membershipRepository
                .findByUserIdAndStatus(adminUserId, MembershipStatus.ACTIVE)
                .stream()
                .findFirst()
                .orElseThrow(() -> new ApiException(ErrorCode.FORBIDDEN, "Demo centre membership is missing."));
        TenantProfileDto tenant = tenantService.findSummary(adminMembership.getTenantId())
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Demo centre not found."));

        AuthenticatedPrincipal adminPrincipal = new AuthenticatedPrincipal(
                adminUser.getId(),
                tenant.id(),
                UUID.randomUUID(),
                tenant.code(),
                adminUser.getEmail(),
                adminUser.getFullName(),
                true,
                Set.of("CENTRE_ADMIN", "TUTOR"),
                Set.of()
        );

        TenantContextHolder.set(new TenantContext(
                tenant.id(),
                adminUser.getId(),
                "ADMIN",
                Set.of("CENTRE_ADMIN"),
                Set.of()
        ));
        try {
            tutorAccountService.enableSelfAsTutor(adminPrincipal, List.of("Mathematics", "Physics"));

            Optional<User> existingTutor = userRepository.findByEmailIgnoreCase(DEMO_TUTOR_EMAIL);
            User tutorUser = existingTutor.orElseGet(() -> {
                TutorAccountService.TutorAccountDto created = tutorAccountService.createTutorAccount(
                        adminPrincipal,
                        new TutorAccountService.CreateTutorAccountCommand(
                                "Ravi Verma (Demo)",
                                DEMO_TUTOR_EMAIL,
                                "+91 9876501122",
                                DEMO_PASSWORD,
                                List.of("Physics", "Chemistry"),
                                Set.of("TUTOR"),
                                List.of(),
                                List.of()
                        )
                );
                return userRepository.findById(created.userId())
                        .orElseThrow(() -> new IllegalStateException("Demo tutor account could not be loaded."));
            });

            return new DemoAccounts(tenant.id(), tenant.code(), adminUser.getId(), tutorUser.getId());
        } finally {
            TenantContextHolder.clear();
        }
    }

    public AuthService.AuthSessionResponse loginAsDemo(DemoRole role, String clientIp, String userAgent) {
        DemoAccounts accounts = ensureDemoAccountsExist();
        DemoRole resolvedRole = role != null ? role : DemoRole.ADMIN;
        String email = resolvedRole == DemoRole.TUTOR ? DEMO_TUTOR_EMAIL : DEMO_ADMIN_EMAIL;
        String ip = StringUtils.hasText(clientIp) ? clientIp.trim() : SEED_IP;

        rateLimiterService.reset("login:email:" + email);
        rateLimiterService.reset("login:ip:" + ip);

        return authService.login(
                new AuthService.LoginCommand(email, DEMO_PASSWORD, accounts.tenantCode()),
                ip,
                userAgent
        );
    }

    public record DemoAccounts(UUID tenantId, String tenantCode, UUID adminUserId, UUID tutorUserId) {
    }
}
