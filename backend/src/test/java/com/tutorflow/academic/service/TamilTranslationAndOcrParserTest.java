package com.tutorflow.academic.service;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.common.config.AiProperties;
import com.tutorflow.common.config.TranslationProperties;
import com.tutorflow.notification.repository.TranslationCacheRepository;
import com.tutorflow.notification.service.TamilTranslationService;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class TamilTranslationAndOcrParserTest {

    @Test
    void translatesTuitionTopicsAndParsesSheetOcrRowsWithFuzzyStudentMatch() {
        TranslationCacheRepository cacheRepo = mock(TranslationCacheRepository.class);
        TranslationProperties props = new TranslationProperties(false, 1000, "/opt/homebrew/bin/tesseract", false);
        TamilTranslationService translator = new TamilTranslationService(
                cacheRepo, props, RestClient.builder(), new ObjectMapper()
        );

        assertThat(translator.translateToTamil("Quadratic Equations")).isEqualTo("இருபடிச் சமன்பாடுகள்");
        assertThat(translator.translateToTamil("Completed Exercise 3.2"))
                .contains("முடிக்கப்பட்டது")
                .contains("பயிற்சி");

        SessionImageExtractorService extractor = new SessionImageExtractorService(
                new AiProperties("", null, null),
                props,
                translator,
                RestClient.builder().build(),
                new ObjectMapper()
        );

        UUID s1 = UUID.randomUUID();
        UUID s2 = UUID.randomUUID();
        List<SessionImageExtractorService.StudentCandidate> students = List.of(
                new SessionImageExtractorService.StudentCandidate(s1, "Iniya Kumar", "ta"),
                new SessionImageExtractorService.StudentCandidate(s2, "Rohan Verma", "en")
        );

        String ocrText = """
                Student Name   Topics   Session Covered
                Iniya K | Quadratic Equations | Completed Exercise 3.2
                Rohan - Trigonometry - Practiced sums 1 to 5
                Iniya K   Algebra   Solved worksheet problems
                """;

        List<SessionImageExtractorService.ExtractedRow> rows =
                extractor.parseOcrTextToRows(ocrText, students, Set.of(s1, s2));

        assertThat(rows).hasSize(3);
        assertThat(rows.get(0).matchedStudentId()).isEqualTo(s1);
        assertThat(rows.get(0).tamilTopics()).isEqualTo("இருபடிச் சமன்பாடுகள்");
        assertThat(rows.get(1).matchedStudentId()).isEqualTo(s2);
        assertThat(rows.get(1).tamilTopics()).isEqualTo("முக்கோணவியல்");
        assertThat(rows.get(2).matchedStudentId()).isEqualTo(s1);
        assertThat(rows.get(2).tamilTopics()).isEqualTo("இயற்கணிதம்");
    }
}
