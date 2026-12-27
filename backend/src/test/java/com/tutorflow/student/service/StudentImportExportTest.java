package com.tutorflow.student.service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class StudentImportExportTest {

    @Test
    void buildsValidCsvAndXlsxTemplatesAndSanitizesFormulas() throws IOException {
        StudentImportExportService svc = new StudentImportExportService(null);

        byte[] csvBytes = svc.buildImportTemplate("csv");
        List<List<String>> csvRows = StudentImportExportService.parseCsv(new ByteArrayInputStream(csvBytes));
        assertThat(csvRows).hasSize(2);
        assertThat(csvRows.get(0)).contains("Student Name", "Education Board", "Preferred Language (en/ta/tanglish)");
        assertThat(csvRows.get(1).get(0)).isEqualTo("Subarshan K");

        byte[] xlsxBytes = svc.buildImportTemplate("xlsx");
        List<List<String>> xlsxRows = StudentImportExportService.parseXlsx(new ByteArrayInputStream(xlsxBytes));
        assertThat(xlsxRows).hasSize(2);
        assertThat(xlsxRows.get(1).get(4)).isEqualTo("TN_STATE");

        assertThat(StudentImportExportService.sanitizeCell("=CMD()")).isEqualTo("'=CMD()");
        assertThat(StudentImportExportService.sanitizeCell("+1234")).isEqualTo("'+1234");
        assertThat(StudentImportExportService.sanitizeCell("Subarshan")).isEqualTo("Subarshan");
    }
}
