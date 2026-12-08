package com.tutorflow.batch.web;

import java.util.List;
import java.util.UUID;

import com.tutorflow.batch.domain.TutorStatus;
import com.tutorflow.batch.service.BatchDtos;
import com.tutorflow.batch.service.TutorDirectoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tenant-scoped tutor directory endpoints for assigning tutors to batches and checking schedule overlaps.
 */
@RestController
@RequestMapping("/api/v1/tutors")
@Tag(name = "Tutors", description = "Tutor directory for batch assignment and schedule validation")
public class TutorController {

    private final TutorDirectoryService tutorDirectoryService;

    public TutorController(TutorDirectoryService tutorDirectoryService) {
        this.tutorDirectoryService = tutorDirectoryService;
    }

    @PostMapping
    @PreAuthorize("hasAuthority('BATCH_MANAGE') or hasAuthority('USERS_MANAGE_TUTORS')")
    @Operation(summary = "Create a tutor profile in the authenticated tuition centre")
    public ResponseEntity<BatchDtos.TutorDto> createTutor(@Valid @RequestBody CreateTutorRequest request) {
        BatchDtos.TutorDto created = tutorDirectoryService.createTutor(
                new TutorDirectoryService.CreateTutorCommand(
                        request.userId(),
                        request.fullName(),
                        request.email(),
                        request.phone(),
                        request.subjects()
                )
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping
    @PreAuthorize("hasAuthority('BATCH_VIEW_ALL') or hasAuthority('BATCH_VIEW_ASSIGNED')")
    @Operation(summary = "List tutors in the authenticated tuition centre")
    public ResponseEntity<List<BatchDtos.TutorDto>> listTutors(
            @RequestParam(required = false) TutorStatus status
    ) {
        return ResponseEntity.ok(tutorDirectoryService.listTutors(status));
    }

    public record CreateTutorRequest(
            UUID userId,
            @NotBlank @Size(min = 2, max = 160) String fullName,
            @Email @Size(max = 255) String email,
            @Size(max = 32) String phone,
            List<@Size(max = 80) String> subjects
    ) {
    }
}
