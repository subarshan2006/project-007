package com.tutorflow.identity.service;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.batch.domain.TutorStatus;
import com.tutorflow.batch.service.BatchDtos;
import com.tutorflow.batch.service.BatchService;
import com.tutorflow.batch.service.TutorDirectoryService;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.error.GlobalExceptionHandler;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.identity.domain.MembershipStatus;
import com.tutorflow.identity.domain.Permission;
import com.tutorflow.identity.domain.PermissionOverrideEffect;
import com.tutorflow.identity.domain.Role;
import com.tutorflow.identity.domain.TenantMembership;
import com.tutorflow.identity.domain.User;
import com.tutorflow.identity.domain.UserPermissionOverride;
import com.tutorflow.identity.domain.UserRole;
import com.tutorflow.identity.domain.UserStatus;
import com.tutorflow.identity.repository.PermissionRepository;
import com.tutorflow.identity.repository.RoleRepository;
import com.tutorflow.identity.repository.TenantMembershipRepository;
import com.tutorflow.identity.repository.UserPermissionOverrideRepository;
import com.tutorflow.identity.repository.UserRepository;
import com.tutorflow.identity.repository.UserRoleRepository;
import com.tutorflow.identity.security.AuthenticatedPrincipal;
import com.tutorflow.identity.security.UserAuthorityResolver;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Manages Sprint 4 centre tutor accounts, solo-teacher dual mode enablement,
 * 9-group granular permission overrides, batch assignments, and safe tutor disabling.
 */
@Service
public class TutorAccountService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final TenantMembershipRepository membershipRepository;
    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final UserRoleRepository userRoleRepository;
    private final UserPermissionOverrideRepository overrideRepository;
    private final UserAuthorityResolver authorityResolver;
    private final CentreMemberService centreMemberService;
    private final TutorDirectoryService tutorDirectoryService;
    private final BatchService batchService;
    private final PasswordEncoder passwordEncoder;
    private final AuditRecorder auditRecorder;

    public TutorAccountService(
            UserRepository userRepository,
            TenantMembershipRepository membershipRepository,
            RoleRepository roleRepository,
            PermissionRepository permissionRepository,
            UserRoleRepository userRoleRepository,
            UserPermissionOverrideRepository overrideRepository,
            UserAuthorityResolver authorityResolver,
            CentreMemberService centreMemberService,
            TutorDirectoryService tutorDirectoryService,
            BatchService batchService,
            PasswordEncoder passwordEncoder,
            AuditRecorder auditRecorder
    ) {
        this.userRepository = userRepository;
        this.membershipRepository = membershipRepository;
        this.roleRepository = roleRepository;
        this.permissionRepository = permissionRepository;
        this.userRoleRepository = userRoleRepository;
        this.overrideRepository = overrideRepository;
        this.authorityResolver = authorityResolver;
        this.centreMemberService = centreMemberService;
        this.tutorDirectoryService = tutorDirectoryService;
        this.batchService = batchService;
        this.passwordEncoder = passwordEncoder;
        this.auditRecorder = auditRecorder;
    }

    @Transactional(readOnly = true)
    public PermissionCatalogDto getPermissionCatalog() {
        List<Permission> allPerms = permissionRepository.findAllByOrderByPermissionGroupAscCodeAsc();
        Map<String, List<PermissionItemDto>> grouped = new LinkedHashMap<>();
        for (Permission p : allPerms) {
            grouped.computeIfAbsent(p.getPermissionGroup(), k -> new ArrayList<>())
                    .add(new PermissionItemDto(p.getCode(), p.getPermissionGroup(), p.getDescription()));
        }

        List<PermissionGroupCatalogDto> groups = grouped.entrySet().stream()
                .map(e -> new PermissionGroupCatalogDto(e.getKey(), List.copyOf(e.getValue())))
                .toList();

        List<RoleBaselineDto> roleBaselines = roleRepository.findAllWithPermissions().stream()
                .map(r -> new RoleBaselineDto(
                        r.getCode(),
                        r.getName(),
                        r.getPermissions().stream().map(Permission::getCode).sorted().toList()
                ))
                .toList();

        return new PermissionCatalogDto(groups, roleBaselines);
    }

    @Transactional(readOnly = true)
    public List<TutorAccountDto> listTutorAccounts() {
        UUID tenantId = TenantContextHolder.requireTenantId();
        List<TenantMembership> memberships = membershipRepository.findByTenantIdOrderByJoinedAtAsc(tenantId);
        Map<UUID, BatchDtos.TutorDto> tutorsByUserId = tutorDirectoryService.mapTutorsByUserId(tenantId);
        Map<UUID, List<BatchDtos.AssignedBatchBrief>> batchesByTutorId = batchService.mapAssignedBatchesByTutor(tenantId);
        Map<UUID, List<PermissionOverrideItemDto>> overridesByUserId = loadOverridesByUser(tenantId);

        List<TutorAccountDto> results = new ArrayList<>(memberships.size());
        for (TenantMembership m : memberships) {
            User user = userRepository.findById(m.getUserId()).orElse(null);
            if (user == null) {
                continue;
            }
            UserAuthorityResolver.RolePermissionBundle bundle =
                    authorityResolver.loadRolesAndPermissions(tenantId, user.getId());
            BatchDtos.TutorDto tutorProfile = tutorsByUserId.get(user.getId());
            List<BatchDtos.AssignedBatchBrief> assignedBatches = tutorProfile != null
                    ? batchesByTutorId.getOrDefault(tutorProfile.id(), List.of())
                    : List.of();
            long pendingSessions = tutorProfile != null
                    ? batchService.countPendingSessionsForTutor(tenantId, tutorProfile.id())
                    : 0L;

            results.add(buildTutorAccountDto(
                    user,
                    m,
                    bundle,
                    tutorProfile,
                    overridesByUserId.getOrDefault(user.getId(), List.of()),
                    assignedBatches,
                    pendingSessions
            ));
        }
        return results;
    }

    @Transactional
    public TutorAccountDto createTutorAccount(AuthenticatedPrincipal actor, CreateTutorAccountCommand cmd) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        String normalizedEmail = cmd.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.findByEmailIgnoreCase(normalizedEmail).isPresent()) {
            throw new ApiException(ErrorCode.CONFLICT, "An account with this email already exists.");
        }

        String rawPassword = StringUtils.hasText(cmd.password()) ? cmd.password() : generateTemporaryPassword();
        if (rawPassword.length() < 8) {
            throw validationError("password", "Password must be at least 8 characters long.");
        }

        User user = new User();
        user.setEmail(normalizedEmail);
        user.setFullName(cmd.fullName().trim());
        user.setPhone(StringUtils.hasText(cmd.phone()) ? cmd.phone().trim() : null);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setStatus(UserStatus.ACTIVE);
        user.setEmailVerified(true);
        User savedUser = userRepository.save(user);

        TenantMembership membership = new TenantMembership();
        membership.setTenantId(tenantId);
        membership.setUserId(savedUser.getId());
        membership.setStatus(MembershipStatus.ACTIVE);
        membership.setOwner(false);
        TenantMembership savedMembership = membershipRepository.save(membership);
        membershipRepository.flush();

        Set<String> targetRoleCodes = normalizeRoleCodes(cmd.roles(), Set.of("TUTOR"));
        List<Role> roles = resolveRoles(targetRoleCodes);
        saveUserRoles(tenantId, savedUser.getId(), roles);

        Set<String> baselinePerms = extractBaselinePermissions(roles);
        replacePermissionOverrides(tenantId, savedUser.getId(), actor.userId(), baselinePerms, cmd.permissionOverrides());

        BatchDtos.TutorDto tutorProfile = tutorDirectoryService.findOrCreateTutorForUser(
                new TutorDirectoryService.CreateTutorCommand(
                        savedUser.getId(),
                        savedUser.getFullName(),
                        savedUser.getEmail(),
                        savedUser.getPhone(),
                        cmd.subjects()
                )
        );

        if (cmd.assignBatchIds() != null && !cmd.assignBatchIds().isEmpty()) {
            batchService.assignBatchesToTutor(tenantId, tutorProfile.id(), cmd.assignBatchIds());
        }

        UserAuthorityResolver.RolePermissionBundle bundle =
                authorityResolver.loadRolesAndPermissions(tenantId, savedUser.getId());
        auditRecorder.record(
                tenantId,
                actor.userId(),
                "TUTOR_ACCOUNT_CREATED",
                "USER",
                savedUser.getId().toString(),
                null,
                Map.of(
                        "email", savedUser.getEmail(),
                        "roles", bundle.roles(),
                        "permissionsCount", bundle.permissions().size()
                )
        );

        return loadSingleTutorAccount(tenantId, savedUser.getId());
    }

    @Transactional
    public TutorAccountDto enableSelfAsTutor(AuthenticatedPrincipal actor, List<String> subjects) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        UUID userId = actor.userId();
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "User account not found."));

        Role tutorRole = roleRepository.findByCode("TUTOR")
                .orElseThrow(() -> new IllegalStateException("System role TUTOR is missing."));
        List<UserRole> existingRoles = userRoleRepository.findByTenantIdAndUserId(tenantId, userId);
        boolean alreadyHasTutorRole = existingRoles.stream()
                .anyMatch(ur -> ur.getRoleId().equals(tutorRole.getId()));
        if (!alreadyHasTutorRole) {
            UserRole ur = new UserRole();
            ur.setTenantId(tenantId);
            ur.setUserId(userId);
            ur.setRoleId(tutorRole.getId());
            userRoleRepository.save(ur);
            userRoleRepository.flush();
        }

        tutorDirectoryService.findOrCreateTutorForUser(
                new TutorDirectoryService.CreateTutorCommand(
                        user.getId(),
                        user.getFullName(),
                        user.getEmail(),
                        user.getPhone(),
                        subjects
                )
        );

        auditRecorder.record(
                tenantId,
                userId,
                "SELF_TUTOR_ENABLED",
                "USER",
                userId.toString(),
                null,
                Map.of("email", user.getEmail())
        );

        return loadSingleTutorAccount(tenantId, userId);
    }

    @Transactional
    public TutorAccountDto updateTutorPermissions(
            AuthenticatedPrincipal actor,
            UUID targetUserId,
            UpdatePermissionsCommand cmd
    ) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        TenantMembership membership = membershipRepository.findByTenantIdAndUserId(tenantId, targetUserId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Member not found in this centre."));
        User targetUser = userRepository.findById(targetUserId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "User account not found."));

        UserAuthorityResolver.RolePermissionBundle beforeBundle =
                authorityResolver.loadRolesAndPermissions(tenantId, targetUserId);

        Set<String> targetRoleCodes = normalizeRoleCodes(cmd.roles(), beforeBundle.roles());
        List<Role> roles = resolveRoles(targetRoleCodes);
        Set<String> baselinePerms = extractBaselinePermissions(roles);
        Set<String> effectivePerms = computeEffectivePermissions(baselinePerms, cmd.permissionOverrides());

        if (membership.isOwner() && !targetRoleCodes.contains("CENTRE_ADMIN")) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "Cannot remove Centre Admin role from the workspace owner."
            );
        }

        boolean wasAdmin = membership.isOwner() || beforeBundle.roles().contains("CENTRE_ADMIN");
        boolean remainsAdminCapable = targetRoleCodes.contains("CENTRE_ADMIN")
                && effectivePerms.contains("CENTRE_MANAGE")
                && effectivePerms.contains("USERS_MANAGE_TUTORS");

        if (wasAdmin && !remainsAdminCapable
                && centreMemberService.countOtherActiveAdmins(tenantId, targetUserId) == 0) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "Cannot revoke core admin privileges from the last active centre administrator."
            );
        }

        userRoleRepository.deleteByTenantIdAndUserId(tenantId, targetUserId);
        userRoleRepository.flush();
        saveUserRoles(tenantId, targetUserId, roles);

        replacePermissionOverrides(tenantId, targetUserId, actor.userId(), baselinePerms, cmd.permissionOverrides());

        if (targetRoleCodes.contains("TUTOR") && targetUser.getStatus() == UserStatus.ACTIVE) {
            tutorDirectoryService.findOrCreateTutorForUser(
                    new TutorDirectoryService.CreateTutorCommand(
                            targetUser.getId(),
                            targetUser.getFullName(),
                            targetUser.getEmail(),
                            targetUser.getPhone(),
                            null
                    )
            );
        }

        UserAuthorityResolver.RolePermissionBundle afterBundle =
                authorityResolver.loadRolesAndPermissions(tenantId, targetUserId);

        auditRecorder.record(
                tenantId,
                actor.userId(),
                "USER_PERMISSIONS_UPDATED",
                "USER",
                targetUserId.toString(),
                Map.of("roles", beforeBundle.roles(), "permissions", beforeBundle.permissions()),
                Map.of("roles", afterBundle.roles(), "permissions", afterBundle.permissions())
        );

        return loadSingleTutorAccount(tenantId, targetUserId);
    }

    @Transactional
    public TutorAccountDto syncTutorBatchAssignments(
            AuthenticatedPrincipal actor,
            UUID targetUserId,
            List<UUID> batchIds
    ) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        User user = userRepository.findById(targetUserId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "User not found."));
        membershipRepository.findByTenantIdAndUserId(tenantId, targetUserId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Member not found in this centre."));

        BatchDtos.TutorDto tutor = tutorDirectoryService.findOrCreateTutorForUser(
                new TutorDirectoryService.CreateTutorCommand(
                        user.getId(),
                        user.getFullName(),
                        user.getEmail(),
                        user.getPhone(),
                        null
                )
        );
        batchService.syncTutorBatches(tenantId, tutor.id(), batchIds);

        auditRecorder.record(
                tenantId,
                actor.userId(),
                "TUTOR_BATCHES_SYNCED",
                "TUTOR_PROFILE",
                tutor.id().toString(),
                null,
                Map.of("batchCount", batchIds != null ? batchIds.size() : 0)
        );

        return loadSingleTutorAccount(tenantId, targetUserId);
    }

    @Transactional
    public DisableTutorResultDto disableTutorAccount(
            AuthenticatedPrincipal actor,
            UUID targetUserId,
            UUID replacementTutorId
    ) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        centreMemberService.updateMemberStatus(
                actor,
                targetUserId,
                MembershipStatus.SUSPENDED,
                UserStatus.DISABLED,
                false
        );

        BatchService.TutorDisableOutcome outcome =
                batchService.deactivateAndReassignTutor(tenantId, targetUserId, replacementTutorId);

        return new DisableTutorResultDto(
                loadSingleTutorAccount(tenantId, targetUserId),
                outcome.updatedBatches(),
                outcome.updatedFutureSessions(),
                replacementTutorId
        );
    }

    @Transactional
    public TutorAccountDto reactivateTutorAccount(AuthenticatedPrincipal actor, UUID targetUserId) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        centreMemberService.updateMemberStatus(
                actor,
                targetUserId,
                MembershipStatus.ACTIVE,
                UserStatus.ACTIVE,
                false
        );
        User user = userRepository.findById(targetUserId).orElseThrow();
        UserAuthorityResolver.RolePermissionBundle bundle =
                authorityResolver.loadRolesAndPermissions(tenantId, targetUserId);
        if (bundle.roles().contains("TUTOR")
                || tutorDirectoryService.mapTutorsByUserId(tenantId).containsKey(targetUserId)) {
            tutorDirectoryService.findOrCreateTutorForUser(
                    new TutorDirectoryService.CreateTutorCommand(
                            user.getId(),
                            user.getFullName(),
                            user.getEmail(),
                            user.getPhone(),
                            null
                    )
            );
        }
        return loadSingleTutorAccount(tenantId, targetUserId);
    }

    @Transactional
    public TutorAccountDto updateTutorProfile(
            AuthenticatedPrincipal actor,
            UUID userId,
            UpdateTutorProfileCommand cmd
    ) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        membershipRepository.findByTenantIdAndUserId(tenantId, userId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Centre member not found."));
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "User not found."));

        if (StringUtils.hasText(cmd.fullName())) {
            user.setFullName(cmd.fullName().trim());
        }
        if (cmd.phone() != null) {
            user.setPhone(StringUtils.hasText(cmd.phone()) ? cmd.phone().trim() : null);
        }
        userRepository.save(user);

        BatchDtos.TutorDto existingTutor = tutorDirectoryService.mapTutorsByUserId(tenantId).get(userId);
        if (existingTutor != null || (cmd.subjects() != null && !cmd.subjects().isEmpty())) {
            tutorDirectoryService.findOrCreateTutorForUser(new TutorDirectoryService.CreateTutorCommand(
                    user.getId(),
                    user.getFullName(),
                    user.getEmail(),
                    user.getPhone(),
                    cmd.subjects()
            ));
        }

        auditRecorder.record(
                tenantId,
                actor.userId(),
                "TUTOR_PROFILE_UPDATED",
                "USER",
                userId.toString(),
                null,
                Map.of("fullName", user.getFullName())
        );

        return loadSingleTutorAccount(tenantId, userId);
    }

    private TutorAccountDto loadSingleTutorAccount(UUID tenantId, UUID userId) {
        TenantMembership membership = membershipRepository.findByTenantIdAndUserId(tenantId, userId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Member not found."));
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "User not found."));
        UserAuthorityResolver.RolePermissionBundle bundle =
                authorityResolver.loadRolesAndPermissions(tenantId, userId);
        BatchDtos.TutorDto tutorProfile = tutorDirectoryService.mapTutorsByUserId(tenantId).get(userId);
        List<BatchDtos.AssignedBatchBrief> assignedBatches = tutorProfile != null
                ? batchService.mapAssignedBatchesByTutor(tenantId).getOrDefault(tutorProfile.id(), List.of())
                : List.of();
        long pendingSessions = tutorProfile != null
                ? batchService.countPendingSessionsForTutor(tenantId, tutorProfile.id())
                : 0L;
        List<PermissionOverrideItemDto> overrides = overrideRepository
                .findByTenantIdAndUserIdWithPermission(tenantId, userId)
                .stream()
                .map(o -> new PermissionOverrideItemDto(o.getPermission().getCode(), o.getEffect()))
                .toList();

        return buildTutorAccountDto(user, membership, bundle, tutorProfile, overrides, assignedBatches, pendingSessions);
    }

    private TutorAccountDto buildTutorAccountDto(
            User user,
            TenantMembership membership,
            UserAuthorityResolver.RolePermissionBundle bundle,
            BatchDtos.TutorDto tutorProfile,
            List<PermissionOverrideItemDto> overrides,
            List<BatchDtos.AssignedBatchBrief> assignedBatches,
            long pendingSessions
    ) {
        return new TutorAccountDto(
                user.getId(),
                tutorProfile != null ? tutorProfile.id() : null,
                user.getFullName(),
                user.getEmail(),
                user.getPhone(),
                user.getStatus(),
                membership.getStatus(),
                membership.isOwner(),
                tutorProfile != null ? tutorProfile.status() : null,
                tutorProfile != null ? tutorProfile.subjects() : List.of(),
                bundle.roles(),
                bundle.permissions(),
                UserAuthorityResolver.resolveAvailableModes(bundle.roles(), bundle.permissions()),
                overrides,
                assignedBatches,
                pendingSessions,
                membership.getJoinedAt(),
                user.getLastLoginAt()
        );
    }

    private Map<UUID, List<PermissionOverrideItemDto>> loadOverridesByUser(UUID tenantId) {
        Map<UUID, List<PermissionOverrideItemDto>> map = new LinkedHashMap<>();
        for (UserPermissionOverride o : overrideRepository.findByTenantIdWithPermission(tenantId)) {
            map.computeIfAbsent(o.getUserId(), k -> new ArrayList<>())
                    .add(new PermissionOverrideItemDto(o.getPermission().getCode(), o.getEffect()));
        }
        return map;
    }

    private Set<String> normalizeRoleCodes(Collection<String> requested, Set<String> fallback) {
        if (requested == null || requested.isEmpty()) {
            if (fallback == null || fallback.isEmpty()) {
                return Set.of("TUTOR");
            }
            return Set.copyOf(fallback);
        }
        Set<String> cleaned = new LinkedHashSet<>();
        for (String r : requested) {
            if (StringUtils.hasText(r)) {
                cleaned.add(r.trim().toUpperCase(Locale.ROOT));
            }
        }
        if (cleaned.isEmpty()) {
            throw validationError("roles", "At least one role must be assigned.");
        }
        return cleaned;
    }

    private List<Role> resolveRoles(Set<String> roleCodes) {
        List<Role> allRoles = roleRepository.findAllWithPermissions();
        Map<String, Role> byCode = allRoles.stream().collect(Collectors.toMap(Role::getCode, r -> r));
        List<Role> resolved = new ArrayList<>(roleCodes.size());
        for (String code : roleCodes) {
            Role role = byCode.get(code);
            if (role == null) {
                throw validationError("roles", "Unknown role code: " + code);
            }
            resolved.add(role);
        }
        return resolved;
    }

    private void saveUserRoles(UUID tenantId, UUID userId, List<Role> roles) {
        List<UserRole> rows = roles.stream().map(role -> {
            UserRole ur = new UserRole();
            ur.setTenantId(tenantId);
            ur.setUserId(userId);
            ur.setRoleId(role.getId());
            return ur;
        }).toList();
        userRoleRepository.saveAll(rows);
    }

    private Set<String> extractBaselinePermissions(List<Role> roles) {
        Set<String> baseline = new LinkedHashSet<>();
        for (Role r : roles) {
            for (Permission p : r.getPermissions()) {
                baseline.add(p.getCode());
            }
        }
        return baseline;
    }

    private Set<String> computeEffectivePermissions(
            Set<String> baselinePerms,
            List<PermissionOverrideItemDto> overrides
    ) {
        Set<String> result = new LinkedHashSet<>(baselinePerms);
        if (overrides != null) {
            for (PermissionOverrideItemDto o : overrides) {
                if (o.permissionCode() == null || o.effect() == null) {
                    continue;
                }
                if (o.effect() == PermissionOverrideEffect.GRANT) {
                    result.add(o.permissionCode().trim().toUpperCase(Locale.ROOT));
                } else if (o.effect() == PermissionOverrideEffect.REVOKE) {
                    result.remove(o.permissionCode().trim().toUpperCase(Locale.ROOT));
                }
            }
        }
        return result;
    }

    private void replacePermissionOverrides(
            UUID tenantId,
            UUID targetUserId,
            UUID grantedByUserId,
            Set<String> baselinePerms,
            List<PermissionOverrideItemDto> overrides
    ) {
        overrideRepository.deleteByTenantIdAndUserId(tenantId, targetUserId);
        overrideRepository.flush();
        if (overrides == null || overrides.isEmpty()) {
            return;
        }
        Map<String, Permission> permissionsByCode = permissionRepository.findAll().stream()
                .collect(Collectors.toMap(Permission::getCode, p -> p));

        Map<String, PermissionOverrideEffect> deduped = new LinkedHashMap<>();
        for (PermissionOverrideItemDto item : overrides) {
            if (item == null || !StringUtils.hasText(item.permissionCode()) || item.effect() == null) {
                continue;
            }
            String code = item.permissionCode().trim().toUpperCase(Locale.ROOT);
            if (!permissionsByCode.containsKey(code)) {
                throw validationError("permissionOverrides", "Unknown permission code: " + code);
            }
            if (item.effect() == PermissionOverrideEffect.GRANT && !baselinePerms.contains(code)) {
                deduped.put(code, PermissionOverrideEffect.GRANT);
            } else if (item.effect() == PermissionOverrideEffect.REVOKE && baselinePerms.contains(code)) {
                deduped.put(code, PermissionOverrideEffect.REVOKE);
            }
        }

        if (deduped.isEmpty()) {
            return;
        }
        List<UserPermissionOverride> rows = deduped.entrySet().stream()
                .map(entry -> {
                    UserPermissionOverride row = new UserPermissionOverride();
                    row.setTenantId(tenantId);
                    row.setUserId(targetUserId);
                    row.setPermission(permissionsByCode.get(entry.getKey()));
                    row.setEffect(entry.getValue());
                    row.setGrantedByUserId(grantedByUserId);
                    return row;
                })
                .toList();
        overrideRepository.saveAll(rows);
    }

    private static String generateTemporaryPassword() {
        byte[] bytes = new byte[18];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static ApiException validationError(String field, String message) {
        return new ApiException(
                ErrorCode.VALIDATION_ERROR,
                "One or more request fields failed validation.",
                null,
                List.of(new GlobalExceptionHandler.FieldViolation(field, message))
        );
    }

    public record PermissionItemDto(String code, String permissionGroup, String description) {
    }

    public record PermissionGroupCatalogDto(String group, List<PermissionItemDto> permissions) {
    }

    public record RoleBaselineDto(String code, String name, List<String> permissions) {
    }

    public record PermissionCatalogDto(
            List<PermissionGroupCatalogDto> groups,
            List<RoleBaselineDto> roles
    ) {
    }

    public record PermissionOverrideItemDto(String permissionCode, PermissionOverrideEffect effect) {
    }

    public record TutorAccountDto(
            UUID userId,
            UUID tutorProfileId,
            String fullName,
            String email,
            String phone,
            UserStatus userStatus,
            MembershipStatus membershipStatus,
            boolean owner,
            TutorStatus tutorStatus,
            List<String> subjects,
            Set<String> roles,
            Set<String> permissions,
            List<String> availableModes,
            List<PermissionOverrideItemDto> permissionOverrides,
            List<BatchDtos.AssignedBatchBrief> assignedBatches,
            long pendingSessionCount,
            java.time.Instant joinedAt,
            java.time.Instant lastLoginAt
    ) {
    }

    public record DisableTutorResultDto(
            TutorAccountDto account,
            int updatedBatches,
            int updatedFutureSessions,
            UUID replacementTutorId
    ) {
    }

    public record CreateTutorAccountCommand(
            String fullName,
            String email,
            String phone,
            String password,
            List<String> subjects,
            Set<String> roles,
            List<PermissionOverrideItemDto> permissionOverrides,
            List<UUID> assignBatchIds
    ) {
    }

    public record UpdatePermissionsCommand(
            Set<String> roles,
            List<PermissionOverrideItemDto> permissionOverrides
    ) {
    }

    public record UpdateTutorProfileCommand(
            String fullName,
            String phone,
            List<String> subjects
    ) {
    }
}
