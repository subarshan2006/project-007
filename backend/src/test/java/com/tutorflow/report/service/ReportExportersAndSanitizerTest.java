package com.tutorflow.report.service;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import com.lowagie.text.pdf.PdfReader;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for formula-injection sanitization, Excel `.xlsx` numeric/string serialization,
 * and multi-page OpenPDF `#0F2744` branded table pagination.
 */
class ReportExportersAndSanitizerTest {

    private final PdfReportExporter pdfExporter = new PdfReportExporter();
    private final ExcelReportExporter excelExporter = new ExcelReportExporter();

    @Test
    void sanitizesFormulaInjectionPayloadsInExcelAndCsvWhilePreservingNumbers() throws Exception {
        assertThat(SpreadsheetSanitizer.sanitizeCellText("=1+1")).isEqualTo("'=1+1");
        assertThat(SpreadsheetSanitizer.sanitizeCellText("+cmd|' /C calc'!A0")).isEqualTo("'+cmd|' /C calc'!A0");
        assertThat(SpreadsheetSanitizer.sanitizeCellText("-2+3")).isEqualTo("'-2+3");
        assertThat(SpreadsheetSanitizer.sanitizeCellText("@SUM(A1:A2)")).isEqualTo("'@SUM(A1:A2)");
        assertThat(SpreadsheetSanitizer.sanitizeCellText("   =evil()")).isEqualTo("'   =evil()");
        assertThat(SpreadsheetSanitizer.sanitizeCellText("Aarav Patel")).isEqualTo("Aarav Patel");

        ReportDtos.ExportTableModel model = new ReportDtos.ExportTableModel(
                "Monthly Attendance Report",
                "Scope: ALL",
                "Apex Academy",
                "Asia/Kolkata",
                List.of("Overall Rate: 88.5%"),
                List.of("Student Name", "Notes", "Amount"),
                List.of(
                        List.of("=cmd|' /C calc'!A0", "@evil_note", new BigDecimal("1500.50")),
                        List.of("+SUM(1,2)", "-1+2", 95)
                )
        );

        byte[] xlsxBytes = excelExporter.exportXlsx(model);
        try (Workbook wb = WorkbookFactory.create(new ByteArrayInputStream(xlsxBytes))) {
            Sheet sheet = wb.getSheetAt(0);
            // Rows: 0 title, 1 subtitle, 2 summary, 3 blank, 4 headers, 5 first data row, 6 second data row
            Row row5 = sheet.getRow(5);
            assertThat(row5.getCell(0).getStringCellValue()).isEqualTo("'=cmd|' /C calc'!A0");
            assertThat(row5.getCell(1).getStringCellValue()).isEqualTo("'@evil_note");
            assertThat(row5.getCell(2).getNumericCellValue()).isEqualTo(1500.50);

            Row row6 = sheet.getRow(6);
            assertThat(row6.getCell(0).getStringCellValue()).isEqualTo("'+SUM(1,2)");
            assertThat(row6.getCell(1).getStringCellValue()).isEqualTo("'-1+2");
            assertThat(row6.getCell(2).getNumericCellValue()).isEqualTo(95.0);
        }

        String csv = new String(excelExporter.exportCsv(model), StandardCharsets.UTF_8);
        assertThat(csv).contains("'=cmd|' /C calc'!A0");
        assertThat(csv).contains("'@evil_note");
        assertThat(csv).contains("'+SUM(1,2)");
    }

    @Test
    void rendersEmptyStateAndHandlesMultiPagePdfPaginationCleanly() throws Exception {
        ReportDtos.ExportTableModel emptyModel = new ReportDtos.ExportTableModel(
                "Finance Report",
                "Period: 2026-12-01 to 2026-12-31",
                "Apex Academy",
                "Asia/Kolkata",
                List.of("No invoices recorded"),
                List.of("Invoice", "Student", "Amount"),
                List.of()
        );
        byte[] emptyPdf = pdfExporter.export(emptyModel);
        try (PdfReader reader = new PdfReader(emptyPdf)) {
            assertThat(reader.getNumberOfPages()).isEqualTo(1);
        }

        List<List<Object>> manyRows = new ArrayList<>();
        for (int i = 1; i <= 75; i++) {
            manyRows.add(List.of("INV-" + i, "Student Name " + i, "Maths Batch", "PAID", "3000.00"));
        }
        ReportDtos.ExportTableModel largeModel = new ReportDtos.ExportTableModel(
                "Large Multi-Page Export",
                "Pagination overflow verification",
                "Apex Academy",
                "Asia/Kolkata",
                List.of("Total rows: 75"),
                List.of("Invoice", "Student", "Batch", "Status", "Amount"),
                manyRows
        );
        byte[] multiPagePdf = pdfExporter.export(largeModel);
        try (PdfReader reader = new PdfReader(multiPagePdf)) {
            assertThat(reader.getNumberOfPages()).isGreaterThanOrEqualTo(2);
        }
    }
}
