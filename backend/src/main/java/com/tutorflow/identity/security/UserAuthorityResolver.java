package com.tutorflow.identity.security;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.identity.domain.AuthSession;
import com.tutorflow.identity.domain.MembershipStatus;
import com.tutorflow.identity.domain.Permission;
import com.tutorflow.identity.domain.PermissionOverrideEffect;
import com.tutorflow.identity.domain.Role;
import com.tutorflow.identity.domain.TenantMembership;
import com.tutorflow.identity.domain.User;
import com.tutorflow.identity.domain.UserPermissionOverride;
import com.tutorflow.identity.domain.UserRole;
import com.tutorflow.identity.domain.UserStatus;
import com.tutorflow.identity.repository.AuthSessionRepository;
import com.tutorflow.identity.repository.RoleRepository;
import com.tutorflow.identity.repository.TenantMembershipRepository;
import com.tutorflow.identity.repository.UserPermissionOverrideRepository;
import com.tutorflow.identity.repository.UserRepository;
import com.tutorflow.identity.repository.UserRoleRepository;
import com.tutorflow.tenant.domain.TenantStatus;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Resolves live session, user, membership, tenant status, and granted authorities on every request
 * so revocations, user deactivation, and tenant suspension take effect immediately.
 */
@Service
public class UserAuthorityResolver {

    private final AuthSessionRepository authSessionRepository;
    private final UserRepository userRepository;
    private final TenantMembershipRepository membershipRepository;
    private final UserRoleRepository userRoleRepository;
    private final RoleRepository roleRepository;
    private final UserPermissionOverrideRepository overrideRepository;
    private final TenantService tenantService;
    private final Clock clock;

    public UserAuthorityResolver(
            AuthSessionRepository authSessionRepository,
            UserRepository userRepository,
            TenantMembershipRepository membershipRepository,
            UserRoleRepository userRoleRepository,
            RoleRepository roleRepository,
            UserPermissionOverrideRepository overrideRepository,
            TenantService tenantService,
            Clock clock
    ) {
        this.authSessionRepository = authSessionRepository;
        this.userRepository = userRepository;
        this.membershipRepository = membershipRepository;
        this.userRoleRepository = userRoleRepository;
        this.roleRepository = roleRepository;
        this.overrideRepository = overrideRepository;
        this.tenantService = tenantService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public AuthenticatedPrincipal resolveAndValidateSession(UUID sessionId, UUID userId, UUID tenantId) {
        Instant now = clock.instant();
        AuthSession session = authSessionRepository.findById(sessionId)
                .filter(s -> s.getUserId().equals(userId) && s.getTenantId().equals(tenantId))
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "Session is invalid or has expired."));

        if (session.getRevokedAt() != null || !session.getExpiresAt().isAfter(now)) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "Session has been revoked or expired.");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "User account no longer exists."));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new ApiException(ErrorCode.FORBIDDEN, "User account is disabled or pending activation.");
        }

        TenantMembership membership = membershipRepository.findByTenantIdAndUserId(tenantId, userId)
                .orElseThrow(() -> new ApiException(ErrorCode.FORBIDDEN, "Workspace membership not found."));
        if (membership.getStatus() != MembershipStatus.ACTIVE) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Workspace membership has been suspended or revoked.");
        }

        TenantProfileDto tenant = tenantService.findSummary(tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.FORBIDDEN, "Tuition centre workspace not found."));
        if (tenant.status() != TenantStatus.ACTIVE) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Tuition centre workspace is suspended or pending activation.");
        }

        RolePermissionBundle bundle = loadRolesAndPermissions(tenantId, userId);
        return new AuthenticatedPrincipal(
                user.getId(),
                tenantId,
                session.getId(),
                tenant.code(),
                user.getEmail(),
                user.getFullName(),
                membership.isOwner(),
                bundle.roles(),
                bundle.permissions()
        );
    }

    @Transactional(readOnly = true)
    public RolePermissionBundle loadRolesAndPermissions(UUID tenantId, UUID userId) {
        List<UserRole> userRoles = userRoleRepository.findByTenantIdAndUserId(tenantId, userId);
        Set<String> roleCodes = new LinkedHashSet<>();
        Set<String> permissionCodes = new LinkedHashSet<>();

        if (!userRoles.isEmpty()) {
            List<UUID> roleIds = userRoles.stream().map(UserRole::getRoleId).toList();
            List<Role> roles = roleRepository.findAllByIdInWithPermissions(roleIds);
            for (Role role : roles) {
                roleCodes.add(role.getCode());
                for (Permission permission : role.getPermissions()) {
                    permissionCodes.add(permission.getCode());
                }
            }
        }

        List<UserPermissionOverride> overrides =
                overrideRepository.findByTenantIdAndUserIdWithPermission(tenantId, userId);
        for (UserPermissionOverride override : overrides) {
            String code = override.getPermission().getCode();
            if (override.getEffect() == PermissionOverrideEffect.GRANT) {
                permissionCodes.add(code);
            } else if (override.getEffect() == PermissionOverrideEffect.REVOKE) {
                permissionCodes.remove(code);
            }
        }

        return new RolePermissionBundle(Set.copyOf(roleCodes), Set.copyOf(permissionCodes));
    }

    public static List<String> resolveAvailableModes(Set<String> roles, Set<String> permissions) {
        Set<String> safeRoles = roles == null ? Set.of() : roles;
        Set<String> safePerms = permissions == null ? Set.of() : permissions;

        boolean canAdmin = safeRoles.contains("CENTRE_ADMIN")
                || hasAny(safePerms,
                        "CENTRE_MANAGE",
                        "USERS_MANAGE_TUTORS",
                        "SETTINGS_MANAGE",
                        "STUDENT_VIEW_ALL",
                        "BATCH_VIEW_ALL",
                        "REPORTS_VIEW_ALL");

        boolean canTutor = safeRoles.contains("TUTOR")
                || hasAny(safePerms,
                        "BATCH_VIEW_ASSIGNED",
                        "STUDENT_VIEW_ASSIGNED",
                        "ATTENDANCE_MARK",
                        "ACADEMICS_MANAGE");

        java.util.ArrayList<String> modes = new java.util.ArrayList<>(2);
        if (canAdmin) {
            modes.add("ADMIN");
        }
        if (canTutor) {
            modes.add("TUTOR");
        }
        if (modes.isEmpty()) {
            modes.add("TUTOR");
        }
        return List.copyOf(modes);
    }

    public static String resolveEffectiveMode(Set<String> roles, Set<String> permissions, String requestedMode) {
        List<String> available = resolveAvailableModes(roles, permissions);
        if (requestedMode != null) {
            String normalized = requestedMode.trim().toUpperCase(java.util.Locale.ROOT);
            if (available.contains(normalized)) {
                return normalized;
            }
        }
        return available.get(0);
    }

    private static boolean hasAny(Set<String> permissions, String... codes) {
        for (String code : codes) {
            if (permissions.contains(code)) {
                return true;
            }
        }
        return false;
    }

    public record RolePermissionBundle(Set<String> roles, Set<String> permissions) {
    }
}
