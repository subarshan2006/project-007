package com.tutorflow.identity.service;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.batch.service.BatchService;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.identity.domain.AuthSession;
import com.tutorflow.identity.domain.MembershipStatus;
import com.tutorflow.identity.domain.TenantMembership;
import com.tutorflow.identity.domain.User;
import com.tutorflow.identity.domain.UserStatus;
import com.tutorflow.identity.repository.AuthSessionRepository;
import com.tutorflow.identity.repository.TenantMembershipRepository;
import com.tutorflow.identity.repository.UserRepository;
import com.tutorflow.identity.security.AuthenticatedPrincipal;
import com.tutorflow.identity.security.UserAuthorityResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manages workspace membership visibility and account/membership status updates with
 * last-active-owner/admin protection and immediate session revocation.
 */
@Service
public class CentreMemberService {

    private final TenantMembershipRepository membershipRepository;
    private final UserRepository userRepository;
    private final UserAuthorityResolver authorityResolver;
    private final AuthSessionRepository sessionRepository;
    private final AuditRecorder auditRecorder;
    private final ObjectProvider<BatchService> batchServiceProvider;
    private final Clock clock;

    public CentreMemberService(
            TenantMembershipRepository membershipRepository,
            UserRepository userRepository,
            UserAuthorityResolver authorityResolver,
            AuthSessionRepository sessionRepository,
            AuditRecorder auditRecorder,
            ObjectProvider<BatchService> batchServiceProvider,
            Clock clock
    ) {
        this.membershipRepository = membershipRepository;
        this.userRepository = userRepository;
        this.authorityResolver = authorityResolver;
        this.sessionRepository = sessionRepository;
        this.auditRecorder = auditRecorder;
        this.batchServiceProvider = batchServiceProvider;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<CentreMemberDto> listCurrentCentreMembers() {
        UUID tenantId = TenantContextHolder.requireTenantId();
        List<TenantMembership> memberships = membershipRepository.findByTenantIdOrderByJoinedAtAsc(tenantId);
        return memberships.stream().map(m -> {
            User user = userRepository.findById(m.getUserId()).orElseThrow();
            UserAuthorityResolver.RolePermissionBundle bundle =
                    authorityResolver.loadRolesAndPermissions(tenantId, m.getUserId());
            return new CentreMemberDto(
                    user.getId(),
                    user.getEmail(),
                    user.getFullName(),
                    user.getPhone(),
                    user.getStatus(),
                    m.getStatus(),
                    m.isOwner(),
                    bundle.roles(),
                    m.getJoinedAt(),
                    user.getLastLoginAt()
            );
        }).toList();
    }

    @Transactional
    public CentreMemberDto updateMemberStatus(
            AuthenticatedPrincipal actor,
            UUID targetUserId,
            MembershipStatus newMembershipStatus,
            UserStatus newUserStatus
    ) {
        return updateMemberStatus(actor, targetUserId, newMembershipStatus, newUserStatus, true);
    }

    @Transactional
    public CentreMemberDto updateMemberStatus(
            AuthenticatedPrincipal actor,
            UUID targetUserId,
            MembershipStatus newMembershipStatus,
            UserStatus newUserStatus,
            boolean autoUnassignTutor
    ) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        TenantMembership membership = membershipRepository.findByTenantIdAndUserId(tenantId, targetUserId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Member not found in this centre."));
        User targetUser = userRepository.findById(targetUserId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "User account not found."));

        UserAuthorityResolver.RolePermissionBundle bundle =
                authorityResolver.loadRolesAndPermissions(tenantId, targetUserId);
        boolean isOwnerOrAdmin = membership.isOwner() || bundle.roles().contains("CENTRE_ADMIN");

        MembershipStatus effectiveMembershipStatus =
                newMembershipStatus != null ? newMembershipStatus : membership.getStatus();
        UserStatus effectiveUserStatus =
                newUserStatus != null ? newUserStatus : targetUser.getStatus();

        boolean willRemainActive = effectiveMembershipStatus == MembershipStatus.ACTIVE
                && effectiveUserStatus == UserStatus.ACTIVE;

        if (isOwnerOrAdmin && !willRemainActive && countOtherActiveAdmins(tenantId, targetUserId) == 0) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "Cannot suspend or disable the last active centre owner/admin."
            );
        }

        Map<String, Object> before = Map.of(
                "membershipStatus", membership.getStatus().name(),
                "userStatus", targetUser.getStatus().name()
        );

        membership.setStatus(effectiveMembershipStatus);
        targetUser.setStatus(effectiveUserStatus);
        membershipRepository.save(membership);
        userRepository.save(targetUser);

        if (!willRemainActive) {
            Instant now = clock.instant();
            List<AuthSession> activeSessions =
                    sessionRepository.findByTenantIdAndUserIdAndRevokedAtIsNull(tenantId, targetUserId);
            for (AuthSession session : activeSessions) {
                session.setRevokedAt(now);
                session.setRevocationReason("MEMBER_STATUS_CHANGED");
            }
            sessionRepository.saveAll(activeSessions);

            if (autoUnassignTutor) {
                BatchService batchService = batchServiceProvider != null ? batchServiceProvider.getIfAvailable() : null;
                if (batchService != null) {
                    batchService.deactivateAndReassignTutor(tenantId, targetUserId, null);
                }
            }
        }

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("membershipStatus", effectiveMembershipStatus.name());
        after.put("userStatus", effectiveUserStatus.name());
        auditRecorder.record(
                tenantId,
                actor.userId(),
                "MEMBER_STATUS_CHANGED",
                "TENANT_MEMBERSHIP",
                membership.getId().toString(),
                before,
                after
        );

        return new CentreMemberDto(
                targetUser.getId(),
                targetUser.getEmail(),
                targetUser.getFullName(),
                targetUser.getPhone(),
                targetUser.getStatus(),
                membership.getStatus(),
                membership.isOwner(),
                bundle.roles(),
                membership.getJoinedAt(),
                targetUser.getLastLoginAt()
        );
    }

    public long countOtherActiveAdmins(UUID tenantId, UUID excludedUserId) {
        return membershipRepository.findByTenantIdOrderByJoinedAtAsc(tenantId).stream()
                .filter(m -> !m.getUserId().equals(excludedUserId))
                .filter(m -> m.getStatus() == MembershipStatus.ACTIVE)
                .filter(m -> {
                    if (m.isOwner()) {
                        return true;
                    }
                    return authorityResolver.loadRolesAndPermissions(tenantId, m.getUserId())
                            .roles().contains("CENTRE_ADMIN");
                })
                .filter(m -> userRepository.findById(m.getUserId())
                        .map(u -> u.getStatus() == UserStatus.ACTIVE)
                        .orElse(false))
                .count();
    }

    public record CentreMemberDto(
            UUID userId,
            String email,
            String fullName,
            String phone,
            UserStatus userStatus,
            MembershipStatus membershipStatus,
            boolean owner,
            java.util.Set<String> roles,
            Instant joinedAt,
            Instant lastLoginAt
    ) {
    }
}
