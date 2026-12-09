package com.tutorflow;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Enforces Sprint 0 modular monolith package boundary rules (ADR-001).
 */
class ModularBoundariesTest {

    private static final Path SOURCE_ROOT = Path.of("src/main/java/com/tutorflow");

    @Test
    void commonModuleDoesNotImportDomainModules() throws IOException {
        assertForbiddenImports(
                SOURCE_ROOT.resolve("common"),
                List.of(
                        "import com.tutorflow.tenant.",
                        "import com.tutorflow.identity.",
                        "import com.tutorflow.audit.",
                        "import com.tutorflow.student.",
                        "import com.tutorflow.batch.",
                        "import com.tutorflow.timetable.",
                        "import com.tutorflow.attendance.",
                        "import com.tutorflow.notification.",
                        "import com.tutorflow.fee.",
                        "import com.tutorflow.academic.",
                        "import com.tutorflow.report.",
                        "import com.tutorflow.dashboard."
                )
        );
    }

    @Test
    void tenantModuleDoesNotDependOnIdentity() throws IOException {
        assertForbiddenImports(
                SOURCE_ROOT.resolve("tenant"),
                List.of(
                        "import com.tutorflow.identity.",
                        "import com.tutorflow.student.",
                        "import com.tutorflow.batch.",
                        "import com.tutorflow.timetable.",
                        "import com.tutorflow.attendance.",
                        "import com.tutorflow.notification.",
                        "import com.tutorflow.fee.",
                        "import com.tutorflow.academic.",
                        "import com.tutorflow.report.",
                        "import com.tutorflow.dashboard."
                )
        );
    }

    @Test
    void auditModuleDoesNotDependOnTenantOrIdentity() throws IOException {
        assertForbiddenImports(
                SOURCE_ROOT.resolve("audit"),
                List.of(
                        "import com.tutorflow.tenant.",
                        "import com.tutorflow.identity.",
                        "import com.tutorflow.student.",
                        "import com.tutorflow.batch.",
                        "import com.tutorflow.timetable.",
                        "import com.tutorflow.attendance.",
                        "import com.tutorflow.notification.",
                        "import com.tutorflow.fee.",
                        "import com.tutorflow.academic.",
                        "import com.tutorflow.report.",
                        "import com.tutorflow.dashboard."
                )
        );
    }

    @Test
    void studentModuleDoesNotDependOnIdentity() throws IOException {
        assertForbiddenImports(
                SOURCE_ROOT.resolve("student"),
                List.of(
                        "import com.tutorflow.identity.",
                        "import com.tutorflow.batch.",
                        "import com.tutorflow.timetable.",
                        "import com.tutorflow.attendance.",
                        "import com.tutorflow.notification.",
                        "import com.tutorflow.fee.",
                        "import com.tutorflow.academic.",
                        "import com.tutorflow.report.",
                        "import com.tutorflow.dashboard."
                )
        );
    }

    @Test
    void batchModuleDoesNotDependOnTimetableOrIdentity() throws IOException {
        assertForbiddenImports(
                SOURCE_ROOT.resolve("batch"),
                List.of(
                        "import com.tutorflow.identity.",
                        "import com.tutorflow.timetable.",
                        "import com.tutorflow.attendance.",
                        "import com.tutorflow.notification.",
                        "import com.tutorflow.fee.",
                        "import com.tutorflow.academic.",
                        "import com.tutorflow.report.",
                        "import com.tutorflow.dashboard."
                )
        );
    }

    @Test
    void timetableModuleDoesNotDependOnIdentity() throws IOException {
        assertForbiddenImports(
                SOURCE_ROOT.resolve("timetable"),
                List.of(
                        "import com.tutorflow.identity.",
                        "import com.tutorflow.attendance.",
                        "import com.tutorflow.notification.",
                        "import com.tutorflow.fee.",
                        "import com.tutorflow.academic.",
                        "import com.tutorflow.report.",
                        "import com.tutorflow.dashboard."
                )
        );
    }

    @Test
    void identityFeeReportAndDashboardModulesRespectLayering() throws IOException {
        assertForbiddenImports(
                SOURCE_ROOT.resolve("identity"),
                List.of(
                        "import com.tutorflow.timetable.",
                        "import com.tutorflow.attendance.",
                        "import com.tutorflow.notification.",
                        "import com.tutorflow.fee.",
                        "import com.tutorflow.academic.",
                        "import com.tutorflow.report.",
                        "import com.tutorflow.dashboard."
                )
        );
        assertForbiddenImports(
                SOURCE_ROOT.resolve("attendance"),
                List.of(
                        "import com.tutorflow.identity.",
                        "import com.tutorflow.notification.",
                        "import com.tutorflow.fee.",
                        "import com.tutorflow.academic.",
                        "import com.tutorflow.report.",
                        "import com.tutorflow.dashboard."
                )
        );
        assertForbiddenImports(
                SOURCE_ROOT.resolve("notification"),
                List.of(
                        "import com.tutorflow.identity.",
                        "import com.tutorflow.fee.",
                        "import com.tutorflow.academic.",
                        "import com.tutorflow.report.",
                        "import com.tutorflow.dashboard."
                )
        );
        assertForbiddenImports(
                SOURCE_ROOT.resolve("fee"),
                List.of(
                        "import com.tutorflow.identity.",
                        "import com.tutorflow.attendance.",
                        "import com.tutorflow.academic.",
                        "import com.tutorflow.report.",
                        "import com.tutorflow.dashboard."
                )
        );
        assertForbiddenImports(
                SOURCE_ROOT.resolve("academic"),
                List.of(
                        "import com.tutorflow.identity.",
                        "import com.tutorflow.report.",
                        "import com.tutorflow.dashboard."
                )
        );
        assertForbiddenImports(
                SOURCE_ROOT.resolve("report"),
                List.of(
                        "import com.tutorflow.identity.",
                        "import com.tutorflow.dashboard."
                )
        );
        assertForbiddenImports(
                SOURCE_ROOT.resolve("dashboard"),
                List.of("import com.tutorflow.identity.")
        );
    }

    private void assertForbiddenImports(Path moduleRoot, List<String> forbiddenPrefixes) throws IOException {
        assertThat(moduleRoot).exists();
        try (Stream<Path> files = Files.walk(moduleRoot)) {
            List<Path> javaFiles = files.filter(p -> p.toString().endsWith(".java")).toList();
            assertThat(javaFiles).isNotEmpty();

            for (Path file : javaFiles) {
                String content = Files.readString(file);
                for (String forbidden : forbiddenPrefixes) {
                    assertThat(content)
                            .as("Boundary violation in %s: must not import %s", file, forbidden)
                            .doesNotContain(forbidden);
                }
            }
        }
    }
}
