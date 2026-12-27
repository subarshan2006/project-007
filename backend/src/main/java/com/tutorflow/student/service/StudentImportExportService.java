package com.tutorflow.student.service;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.student.domain.GuardianConsentStatus;
import com.tutorflow.student.domain.GuardianRelationship;
import com.tutorflow.student.domain.StudentStatus;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

/**
 * Handles CSV/Excel student bulk import templates, row parsing with duplicate protection,
 * and formula-injection-safe export of authorised student records.
 */
@Service
public class StudentImportExportService {

    private static final List<String> TEMPLATE_HEADERS = List.of(
            "Student Name",
            "Student ID (Optional)",
            "Standard",
            "School Name",
            "Education Board",
            "Subjects (comma-separated)",
            "Joining Date (YYYY-MM-DD)",
            "Parent Name",
            "Primary WhatsApp",
            "Alternative Contact",
            "Preferred Language (en/ta/tanglish)",
            "Monthly Fee",
            "Fee Due Day (1-28)"
    );

    private final StudentService studentService;

    public StudentImportExportService(StudentService studentService) {
        this.studentService = studentService;
    }

    public byte[] buildImportTemplate(String format) {
        List<List<String>> rows = List.of(
                TEMPLATE_HEADERS,
                List.of(
                        "Subarshan K",
                        "",
                        "Grade 10",
                        "Government Higher Secondary School",
                        "TN_STATE",
                        "Mathematics, Science",
                        LocalDate.now().toString(),
                        "Karthik K",
                        "+919876543210",
                        "",
                        "ta",
                        "1500",
                        "5"
                )
        );
        return "xlsx".equalsIgnoreCase(format) ? writeXlsx("Student Import Template", rows) : writeCsv(rows);
    }

    public byte[] exportStudents(
            String format,
            String query,
            StudentStatus status,
            String grade,
            String subject,
            UUID batchId,
            UUID tutorId,
            String feeStatus,
            String scope
    ) {
        List<StudentDtos.StudentDto> items = studentService
                .listStudents(query, status, grade, subject, batchId, tutorId, feeStatus, scope, 0, 100)
                .items();

        List<List<String>> rows = new ArrayList<>();
        rows.add(List.of(
                "Student ID", "Student Name", "Standard", "School Name", "Education Board",
                "Subjects", "Status", "Joining Date", "Parent Name", "Primary WhatsApp",
                "Alternative Contact", "Preferred Language", "Monthly Fee", "Due Day"
        ));
        for (StudentDtos.StudentDto s : items) {
            StudentDtos.LinkedGuardianSummary primary = s.guardians().stream()
                    .filter(StudentDtos.LinkedGuardianSummary::primaryContact)
                    .findFirst()
                    .orElse(s.guardians().isEmpty() ? null : s.guardians().get(0));
            rows.add(List.of(
                    s.admissionNumber(),
                    s.fullName(),
                    s.grade(),
                    s.schoolName() != null ? s.schoolName() : "",
                    s.educationBoard() != null ? s.educationBoard() : "",
                    String.join(", ", s.subjects()),
                    s.status().name(),
                    s.joiningDate() != null ? s.joiningDate().toString() : "",
                    primary != null ? primary.fullName() : "",
                    primary != null ? primary.primaryPhone() : "",
                    s.alternativeContactNumber() != null ? s.alternativeContactNumber() : "",
                    s.preferredLanguage() != null ? s.preferredLanguage() : "en",
                    s.monthlyFeeAmount() != null ? s.monthlyFeeAmount().toPlainString() : "",
                    s.feeDueDay() != null ? String.valueOf(s.feeDueDay()) : ""
            ));
        }
        return "xlsx".equalsIgnoreCase(format) ? writeXlsx("Students Export", rows) : writeCsv(rows);
    }

    public StudentDtos.ImportStudentsResponse importStudents(MultipartFile file, boolean skipDuplicates) {
        if (file == null || file.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Upload a non-empty CSV or XLSX file.");
        }
        String filename = file.getOriginalFilename() != null
                ? file.getOriginalFilename().toLowerCase(Locale.ROOT)
                : "";
        List<List<String>> rows;
        try {
            if (filename.endsWith(".xlsx")) {
                rows = parseXlsx(file.getInputStream());
            } else {
                rows = parseCsv(file.getInputStream());
            }
        } catch (IOException ex) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Unable to read import file: " + ex.getMessage());
        }

        if (rows.size() <= 1) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Import file contains no student data rows.");
        }

        List<StudentDtos.StudentDto> created = new ArrayList<>();
        List<StudentDtos.ImportErrorRow> errors = new ArrayList<>();
        int skippedDuplicates = 0;

        for (int i = 1; i < rows.size(); i++) {
            List<String> cols = rows.get(i);
            int rowNum = i + 1;
            String name = col(cols, 0);
            if (!StringUtils.hasText(name)) {
                continue;
            }
            String admissionNo = col(cols, 1);
            String grade = col(cols, 2);
            String schoolName = col(cols, 3);
            String board = col(cols, 4);
            String subjectsRaw = col(cols, 5);
            String joiningRaw = col(cols, 6);
            String parentName = col(cols, 7);
            String primaryPhone = col(cols, 8);
            String altContact = col(cols, 9);
            String language = col(cols, 10);
            String monthlyFeeRaw = col(cols, 11);
            String dueDayRaw = col(cols, 12);

            if (!StringUtils.hasText(grade)) {
                errors.add(new StudentDtos.ImportErrorRow(rowNum, name, "Standard/Grade is required."));
                continue;
            }

            if (skipDuplicates && !studentService.findDuplicateCandidates(name, primaryPhone).isEmpty()) {
                skippedDuplicates++;
                continue;
            }

            try {
                LocalDate joiningDate = StringUtils.hasText(joiningRaw)
                        ? LocalDate.parse(joiningRaw.trim())
                        : LocalDate.now();
                List<String> subjects = StringUtils.hasText(subjectsRaw)
                        ? Arrays.stream(subjectsRaw.split(","))
                        .map(String::trim)
                        .filter(StringUtils::hasText)
                        .toList()
                        : List.of();
                BigDecimal fee = StringUtils.hasText(monthlyFeeRaw)
                        ? new BigDecimal(monthlyFeeRaw.trim())
                        : null;
                Integer dueDay = StringUtils.hasText(dueDayRaw)
                        ? Integer.parseInt(dueDayRaw.trim())
                        : null;

                List<StudentService.InitialGuardianAttachment> guardians = new ArrayList<>();
                if (StringUtils.hasText(parentName) && StringUtils.hasText(primaryPhone)) {
                    guardians.add(new StudentService.InitialGuardianAttachment(
                            null,
                            new GuardianService.CreateGuardianCommand(
                                    parentName,
                                    primaryPhone,
                                    altContact,
                                    null,
                                    true,
                                    primaryPhone,
                                    GuardianConsentStatus.OPTED_IN,
                                    "BULK_IMPORT",
                                    StringUtils.hasText(language) ? language.trim().toLowerCase(Locale.ROOT) : "en"
                            ),
                            GuardianRelationship.LEGAL_GUARDIAN,
                            true,
                            true
                    ));
                }

                StudentDtos.StudentDto dto = studentService.createStudent(
                        new StudentService.CreateStudentCommand(
                                name,
                                admissionNo,
                                schoolName,
                                board,
                                grade,
                                subjects,
                                null,
                                joiningDate,
                                null,
                                altContact,
                                language,
                                null,
                                "Imported via spreadsheet",
                                fee,
                                dueDay,
                                Boolean.TRUE,
                                guardians
                        ),
                        null
                );
                created.add(dto);
            } catch (Exception ex) {
                errors.add(new StudentDtos.ImportErrorRow(rowNum, name, ex.getMessage()));
            }
        }

        return new StudentDtos.ImportStudentsResponse(
                rows.size() - 1,
                created.size(),
                skippedDuplicates,
                errors.size(),
                created,
                errors
        );
    }

    static List<List<String>> parseCsv(InputStream inputStream) throws IOException {
        List<List<String>> rows = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) continue;
                rows.add(splitCsvLine(line));
            }
        }
        return rows;
    }

    private static List<String> splitCsvLine(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    current.append('"');
                    i++;
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (ch == ',' && !inQuotes) {
                cells.add(current.toString().trim());
                current.setLength(0);
            } else {
                current.append(ch);
            }
        }
        cells.add(current.toString().trim());
        return cells;
    }

    static List<List<String>> parseXlsx(InputStream inputStream) throws IOException {
        List<List<String>> rows = new ArrayList<>();
        DataFormatter formatter = new DataFormatter();
        try (Workbook wb = new XSSFWorkbook(inputStream)) {
            if (wb.getNumberOfSheets() == 0) return rows;
            Sheet sheet = wb.getSheetAt(0);
            for (Row row : sheet) {
                List<String> cells = new ArrayList<>();
                int last = Math.max(row.getLastCellNum(), TEMPLATE_HEADERS.size());
                for (int c = 0; c < last; c++) {
                    Cell cell = row.getCell(c);
                    cells.add(cell != null ? formatter.formatCellValue(cell).trim() : "");
                }
                if (cells.stream().anyMatch(StringUtils::hasText)) {
                    rows.add(cells);
                }
            }
        }
        return rows;
    }

    static byte[] writeCsv(List<List<String>> rows) {
        StringBuilder sb = new StringBuilder();
        for (List<String> row : rows) {
            for (int i = 0; i < row.size(); i++) {
                if (i > 0) sb.append(',');
                String safe = sanitizeCell(row.get(i));
                sb.append('"').append(safe.replace("\"", "\"\"")).append('"');
            }
            sb.append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    static byte[] writeXlsx(String sheetName, List<List<String>> rows) {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet(sheetName);
            for (int r = 0; r < rows.size(); r++) {
                Row row = sheet.createRow(r);
                List<String> vals = rows.get(r);
                for (int c = 0; c < vals.size(); c++) {
                    row.createCell(c).setCellValue(sanitizeCell(vals.get(c)));
                }
            }
            wb.write(out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "Failed to generate Excel file.");
        }
    }

    static String sanitizeCell(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        char first = raw.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            return "'" + raw;
        }
        return raw;
    }

    private static String col(List<String> cols, int idx) {
        return idx < cols.size() ? cols.get(idx) : "";
    }
}
