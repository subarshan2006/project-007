package com.tutorflow.common.web;

import java.time.Instant;
import java.util.Arrays;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.env.Environment;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Foundation health endpoint verifying backend availability and UTC clock alignment.
 */
@RestController
@RequestMapping("/api/v1/system")
@Tag(name = "System", description = "Foundation platform health and metadata endpoints")
public class SystemHealthController {

    private final Environment environment;

    public SystemHealthController(Environment environment) {
        this.environment = environment;
    }

    @GetMapping("/health")
    @Operation(summary = "Check system availability", description = "Returns service status and UTC timestamp.")
    public ResponseEntity<SystemHealthResponse> health() {
        String activeProfile = Arrays.stream(environment.getActiveProfiles())
                .findFirst()
                .orElse("default");
        return ResponseEntity.ok(new SystemHealthResponse(
                "UP",
                "tutorflow-backend",
                activeProfile,
                Instant.now()
        ));
    }

    public record SystemHealthResponse(
            String status,
            String service,
            String profile,
            Instant utcTimestamp
    ) {
    }
}
