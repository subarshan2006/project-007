package com.tutorflow.academic.web;

import java.util.List;

import com.tutorflow.academic.service.EarlyWarningService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/early-warnings")
@Tag(name = "Early-Warning Alerts", description = "Private rule-based student attendance, homework, and exam trend alerts")
public class EarlyWarningController {

    private final EarlyWarningService earlyWarningService;

    public EarlyWarningController(EarlyWarningService earlyWarningService) {
        this.earlyWarningService = earlyWarningService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ATTENDANCE_MARK') or hasAuthority('STUDENT_VIEW_ALL') or hasAuthority('STUDENT_VIEW_ASSIGNED')")
    @Operation(summary = "List active rule-based student early-warning alerts for Admin and authorised tutors")
    public ResponseEntity<List<EarlyWarningService.StudentAlertDto>> listAlerts() {
        return ResponseEntity.ok(earlyWarningService.evaluateAlerts());
    }

    @GetMapping("/config")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('CENTRE_MANAGE') or hasAuthority('SETTINGS_MANAGE')")
    @Operation(summary = "Get configurable Early-Warning rule thresholds")
    public ResponseEntity<EarlyWarningService.AlertConfigDto> getConfig() {
        return ResponseEntity.ok(earlyWarningService.getConfig());
    }

    @PutMapping("/config")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('SETTINGS_MANAGE')")
    @Operation(summary = "Update Early-Warning rule thresholds")
    public ResponseEntity<EarlyWarningService.AlertConfigDto> updateConfig(
            @RequestBody EarlyWarningService.AlertConfigDto req
    ) {
        return ResponseEntity.ok(earlyWarningService.updateConfig(req));
    }
}
