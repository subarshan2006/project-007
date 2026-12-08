package com.tutorflow.identity.web;

import java.util.List;
import java.util.UUID;

import com.tutorflow.identity.domain.MembershipStatus;
import com.tutorflow.identity.domain.UserStatus;
import com.tutorflow.identity.security.AuthenticatedPrincipal;
import com.tutorflow.identity.service.CentreMemberService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tenant-scoped member directory and status administration with last-admin protection.
 */
@RestController
@RequestMapping("/api/v1/centre/members")
@Tag(name = "Centre Members", description = "Tenant-scoped member directory and account status administration")
public class CentreMemberController {

    private final CentreMemberService memberService;

    public CentreMemberController(CentreMemberService memberService) {
        this.memberService = memberService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('USERS_MANAGE_TUTORS')")
    @Operation(summary = "List members belonging to the authenticated tuition centre")
    public ResponseEntity<List<CentreMemberService.CentreMemberDto>> listMembers() {
        return ResponseEntity.ok(memberService.listCurrentCentreMembers());
    }

    @PatchMapping("/{userId}/status")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('USERS_MANAGE_TUTORS')")
    @Operation(summary = "Update a member's account or workspace membership status")
    public ResponseEntity<CentreMemberService.CentreMemberDto> updateMemberStatus(
            @AuthenticationPrincipal AuthenticatedPrincipal actor,
            @PathVariable UUID userId,
            @Valid @RequestBody UpdateMemberStatusRequest request
    ) {
        return ResponseEntity.ok(memberService.updateMemberStatus(
                actor,
                userId,
                request.membershipStatus(),
                request.userStatus()
        ));
    }

    public record UpdateMemberStatusRequest(
            MembershipStatus membershipStatus,
            UserStatus userStatus
    ) {
    }
}
