package com.tutorflow.academic.service;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.academic.service.SessionImageExtractorService.ExtractionResult;
import com.tutorflow.academic.service.SessionImageExtractorService.StudentCandidate;
import com.tutorflow.academic.service.SessionImageExtractorService.UploadedPage;
import com.tutorflow.common.config.AiProperties;
import com.tutorflow.common.config.TranslationProperties;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DailyStudyScannerTest {

    @Test
    void handlesMultiPagePdfAndComputesSha256AndPrintableRegisterPdf() {
        SessionImageExtractorService extractor = new SessionImageExtractorService(
                new AiProperties(null, null, null),
                new TranslationProperties(false, 2500, null, false),
                null,
                RestClient.create(),
                new ObjectMapper()
        );

        UUID s1 = UUID.randomUUID();
        UUID s2 = UUID.randomUUID();
        List<StudentCandidate> students = List.of(
                new StudentCandidate(s1, "Subarshan", "en"),
                new StudentCandidate(s2, "Superson", "ta")
        );

        byte[] p1 = "%PDF-1.4 fake-page-1".getBytes(StandardCharsets.UTF_8);
        byte[] p2 = "%PDF-1.4 fake-page-2".getBytes(StandardCharsets.UTF_8);

        ExtractionResult result = extractor.extractFromPages(
                List.of(
                        new UploadedPage(p1, "application/pdf", "sheet1.pdf", 1),
                        new UploadedPage(p2, "application/pdf", "sheet2.pdf", 2)
                ),
                students,
                Set.of(s1, s2)
        );

        assertEquals(2, result.pageCount());
        assertEquals(2, result.fileHashes().size());
        assertEquals(64, result.fileHashes().get(0).length());
        assertFalse(result.rows().isEmpty());

        DailyStudyRegisterPdfExporter exporter = new DailyStudyRegisterPdfExporter();
        byte[] pdf = exporter.renderTemplatePdf(
                "Apex Tuition",
                "Class 10 Maths",
                LocalDate.of(2026, 12, 27),
                List.of(
                        new DailyStudyRegisterPdfExporter.StudentRow("ST001", "Subarshan"),
                        new DailyStudyRegisterPdfExporter.StudentRow("ST002", "Superson")
                )
        );
        assertTrue(pdf.length > 500);
        String header = new String(pdf, 0, 4, StandardCharsets.US_ASCII);
        assertEquals("%PDF", header);
    }
}
