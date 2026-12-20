package com.tutorflow.bootstrap;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import com.tutorflow.batch.repository.BatchRepository;
import com.tutorflow.batch.service.BatchDtos;
import com.tutorflow.batch.service.BatchService;
import com.tutorflow.batch.service.TutorDirectoryService;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.identity.service.DevDemoAuthService;
import com.tutorflow.student.domain.GuardianConsentStatus;
import com.tutorflow.student.domain.GuardianRelationship;
import com.tutorflow.student.service.GuardianService;
import com.tutorflow.student.service.StudentDtos;
import com.tutorflow.student.service.StudentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Seeds a sample local development tuition centre workspace ("Apex Demo Academy") once when empty
 * so the Demo Login button lands on populated batches, students, and tutor assignments.
 */
@Component
@Profile("dev")
public class DevDemoWorkspaceSeeder {

    private static final Logger log = LoggerFactory.getLogger(DevDemoWorkspaceSeeder.class);

    private final DevDemoAuthService devDemoAuthService;
    private final BatchRepository batchRepository;
    private final BatchService batchService;
    private final TutorDirectoryService tutorDirectoryService;
    private final StudentService studentService;

    public DevDemoWorkspaceSeeder(
            DevDemoAuthService devDemoAuthService,
            BatchRepository batchRepository,
            BatchService batchService,
            TutorDirectoryService tutorDirectoryService,
            StudentService studentService
    ) {
        this.devDemoAuthService = devDemoAuthService;
        this.batchRepository = batchRepository;
        this.batchService = batchService;
        this.tutorDirectoryService = tutorDirectoryService;
        this.studentService = studentService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void seedDemoWorkspaceOnStartup() {
        DevDemoAuthService.DemoAccounts accounts;
        try {
            accounts = devDemoAuthService.ensureDemoAccountsExist();
        } catch (Exception ex) {
            log.warn("Skipping dev demo workspace seeding on startup: {}", ex.getMessage());
            return;
        }
        if (!batchRepository.findByTenantIdOrderByNameAsc(accounts.tenantId()).isEmpty()) {
            return;
        }

        TenantContextHolder.set(new TenantContext(
                accounts.tenantId(),
                accounts.adminUserId(),
                "ADMIN",
                Set.of("CENTRE_ADMIN", "TUTOR"),
                Set.of()
        ));
        try {
            var tutors = tutorDirectoryService.listTutors(null);
            var tutorProfileId = tutors.stream()
                    .filter(t -> accounts.tutorUserId().equals(t.userId()))
                    .map(BatchDtos.TutorDto::id)
                    .findFirst()
                    .orElse(null);
            var adminTutorProfileId = tutors.stream()
                    .filter(t -> accounts.adminUserId().equals(t.userId()))
                    .map(BatchDtos.TutorDto::id)
                    .findFirst()
                    .orElse(tutorProfileId);

            BatchDtos.BatchDto physicsBatch = batchService.createBatch(new BatchService.CreateBatchCommand(
                    "Grade 10 Physics Morning",
                    "PHY-10A",
                    List.of("Physics"),
                    "Grade 10",
                    20,
                    tutorProfileId,
                    "Room 101",
                    "Demo morning batch"
            ));

            BatchDtos.BatchDto mathBatch = batchService.createBatch(new BatchService.CreateBatchCommand(
                    "Grade 12 Calculus Evening",
                    "MATH-12B",
                    List.of("Mathematics"),
                    "Grade 12",
                    25,
                    adminTutorProfileId,
                    "Room 202",
                    "Demo evening batch"
            ));

            LocalDate today = LocalDate.now();
            StudentDtos.StudentDto aarav = studentService.createStudent(
                    new StudentService.CreateStudentCommand(
                            "Aarav Nair",
                            "DEMO-1001",
                            "National Public School",
                            "Grade 10",
                            List.of("Physics", "Mathematics"),
                            today.minusDays(20),
                            null,
                            "Demo student profile",
                            List.of(new StudentService.InitialGuardianAttachment(
                                    null,
                                    new GuardianService.CreateGuardianCommand(
                                            "Priya Nair",
                                            "+91 9811100001",
                                            null,
                                            "priya.nair@demo.local",
                                            true,
                                            "+91 9811100001",
                                            GuardianConsentStatus.OPTED_IN,
                                            "DEMO_SEED",
                                            "en"
                                    ),
                                    GuardianRelationship.MOTHER,
                                    true,
                                    true
                            ))
                    ),
                    null
            );

            StudentDtos.StudentDto diya = studentService.createStudent(
                    new StudentService.CreateStudentCommand(
                            "Diya Kulkarni",
                            "DEMO-1002",
                            "Delhi Public School",
                            "Grade 10",
                            List.of("Physics"),
                            today.minusDays(15),
                            null,
                            "Demo student profile",
                            List.of(new StudentService.InitialGuardianAttachment(
                                    null,
                                    new GuardianService.CreateGuardianCommand(
                                            "Rajesh Kulkarni",
                                            "+91 9811100002",
                                            null,
                                            "rajesh.kulkarni@demo.local",
                                            true,
                                            "+91 9811100002",
                                            GuardianConsentStatus.OPTED_IN,
                                            "DEMO_SEED",
                                            "en"
                                    ),
                                    GuardianRelationship.FATHER,
                                    true,
                                    true
                            ))
                    ),
                    null
            );

            StudentDtos.StudentDto kabir = studentService.createStudent(
                    new StudentService.CreateStudentCommand(
                            "Kabir Mehta",
                            "DEMO-1201",
                            "Bishop Cotton Boys",
                            "Grade 12",
                            List.of("Mathematics"),
                            today.minusDays(10),
                            null,
                            "Demo student profile",
                            List.of(new StudentService.InitialGuardianAttachment(
                                    null,
                                    new GuardianService.CreateGuardianCommand(
                                            "Ananya Mehta",
                                            "+91 9811100003",
                                            null,
                                            "ananya.mehta@demo.local",
                                            true,
                                            "+91 9811100003",
                                            GuardianConsentStatus.OPTED_IN,
                                            "DEMO_SEED",
                                            "en"
                                    ),
                                    GuardianRelationship.MOTHER,
                                    true,
                                    true
                            ))
                    ),
                    null
            );

            batchService.enrollStudent(physicsBatch.id(), aarav.id(), today.minusDays(20), null, false);
            batchService.enrollStudent(physicsBatch.id(), diya.id(), today.minusDays(15), null, false);
            batchService.enrollStudent(mathBatch.id(), kabir.id(), today.minusDays(10), null, false);

            log.info("Seeded local development demo workspace '{}' (code={})",
                    DevDemoAuthService.DEMO_CENTRE_NAME, DevDemoAuthService.DEMO_CENTRE_CODE);
        } finally {
            TenantContextHolder.clear();
        }
    }
}
