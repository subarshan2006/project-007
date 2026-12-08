package com.tutorflow.dashboard.web;

import com.tutorflow.dashboard.service.DashboardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Sprint 4 operational dashboards for Admin Mode and strictly assigned-scope Tutor Mode.
 */
@RestController
@RequestMapping("/api/v1/dashboard")
@Tag(name = "Dashboards", description = "Role-scoped Admin and Tutor overview dashboards")
public class DashboardController {

    private final DashboardService dashboardService;

    public DashboardController(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GetMapping("/admin")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('STUDENT_VIEW_ALL') or hasAuthority('BATCH_VIEW_ALL')")
    @Operation(summary = "Get centre-wide Admin dashboard metrics, today's classes, alerts, and future sprint hooks")
    public ResponseEntity<DashboardService.AdminDashboardDto> getAdminDashboard() {
        return ResponseEntity.ok(dashboardService.getAdminDashboard());
    }

    @GetMapping("/tutor")
    @PreAuthorize("hasAuthority('BATCH_VIEW_ASSIGNED') or hasAuthority('ATTENDANCE_MARK') or hasAuthority('STUDENT_VIEW_ASSIGNED')")
    @Operation(summary = "Get Tutor dashboard strictly scoped to the caller's assigned batches, classes, and students")
    public ResponseEntity<DashboardService.TutorDashboardDto> getTutorDashboard() {
        return ResponseEntity.ok(dashboardService.getTutorDashboard());
    }
}
