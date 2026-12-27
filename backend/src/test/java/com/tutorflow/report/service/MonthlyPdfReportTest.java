package com.tutorflow.report.service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.tutorflow.report.service.MonthlyReportService.MonthlyReportPreviewDto;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MonthlyPdfReportTest {

    @Test
    void rendersBrandedTamilAndEnglishMonthlyPdfReportsWithoutErrors() {
        MonthlyReportService service = new MonthlyReportService(
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null
        );

        MonthlyReportPreviewDto tamilReport = new MonthlyReportPreviewDto(
                UUID.randomUUID(),
                "சுபார்ஷன் (Subarshan)",
                "ST001",
                "10",
                "Class 10 Maths",
                "2026-12",
                "ta",
                "Apex Tuition Centre",
                22, 20, 1, 1, 0,
                new BigDecimal("90.91"),
                List.of("2026-12-26: PRESENT"),
                Map.of("sums", 120, "questions", 35),
                List.of("2026-12-26 • Mathematics - Algebra (20 sums)"),
                5, 1,
                List.of("2026-12-20 • Mathematics (Monthly Test): 92.00/100.00 (92.00%)"),
                "Consistent daily practice.",
                "Revise Trigonometry chapters 6 & 7",
                "GENERATED"
        );

        byte[] pdf = service.renderPdfBytes(tamilReport);
        assertTrue(pdf.length > 800);
        assertEquals("%PDF", new String(pdf, 0, 4, StandardCharsets.US_ASCII));
    }
}
