package com.tutorflow.academic.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.academic.domain.DailyStudyActivity;
import com.tutorflow.academic.service.DailyStudyDtos.ParseMessageResponseDto;
import com.tutorflow.academic.service.DailyStudyDtos.ParsedStudentRecordDto;
import com.tutorflow.academic.service.DailyStudyDtos.StudentMatchStatus;
import com.tutorflow.academic.service.DailyStudyMessageParserService.AuthorizedStudentCandidate;
import com.tutorflow.common.config.AiProperties;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DailyStudyMessageParserTest {

    private final DailyStudyMessageParserService parser = new DailyStudyMessageParserService(
            new AiProperties(null, null, null),
            null,
            RestClient.create(),
            new ObjectMapper()
    );

    private final UUID subarshanId = UUID.randomUUID();
    private final UUID supersonId = UUID.randomUUID();
    private final UUID priyaId = UUID.randomUUID();
    private final UUID arjunKId = UUID.randomUUID();
    private final UUID arjunRId = UUID.randomUUID();

    private final List<AuthorizedStudentCandidate> roster = List.of(
            new AuthorizedStudentCandidate(subarshanId, "Subarshan", "ST001", "en"),
            new AuthorizedStudentCandidate(supersonId, "Superson", "ST002", "ta"),
            new AuthorizedStudentCandidate(priyaId, "Priya Devi", "ST003", "tanglish"),
            new AuthorizedStudentCandidate(arjunKId, "Arjun Kumar", "ST004", "en"),
            new AuthorizedStudentCandidate(arjunRId, "Arjun Raj", "ST005", "en")
    );

    @Test
    void parsesMultiStudentAndMultiSubjectMessageWithoutInventingCorrectAnswers() {
        String msg = """
                Subarshan completed 20 sums in Algebra and 10 sums in Trigonometry.
                Superson completed 15 sums in Algebra.
                Priya completed English grammar exercises 1 to 10.
                """;

        ParseMessageResponseDto res = parser.parseMessage(
                msg, LocalDate.of(2026, 12, 27), null, roster, Set.of(subarshanId, supersonId, priyaId)
        );

        assertEquals(3, res.records().size());

        ParsedStudentRecordDto subarshan = res.records().get(0);
        assertEquals(subarshanId, subarshan.matchedStudentId());
        assertEquals(StudentMatchStatus.MATCHED, subarshan.matchStatus());
        assertEquals(2, subarshan.activities().size());
        assertEquals("Mathematics", subarshan.activities().get(0).subject());
        assertEquals(20, subarshan.activities().get(0).quantity());
        assertEquals("sums", subarshan.activities().get(0).unit());
        assertNull(subarshan.activities().get(0).correctAnswers(), "Must never invent correctAnswers");
        assertEquals("Mathematics", subarshan.activities().get(1).subject());
        assertEquals(10, subarshan.activities().get(1).quantity());
        assertNull(subarshan.activities().get(1).correctAnswers());

        ParsedStudentRecordDto superson = res.records().get(1);
        assertEquals(supersonId, superson.matchedStudentId());
        assertEquals(1, superson.activities().size());
        assertEquals(15, superson.activities().getFirst().quantity());

        ParsedStudentRecordDto priya = res.records().get(2);
        assertEquals(priyaId, priya.matchedStudentId());
        assertEquals("English", priya.activities().getFirst().subject());
        assertEquals(10, priya.activities().getFirst().quantity());
        assertEquals("exercises", priya.activities().getFirst().unit());
    }

    @Test
    void parsesDashDelimitedAndTanglishInputsAndFlagsAmbiguousNames() {
        String msg = """
                Subarshan - Maths - Algebra - 20 sums
                Arjun studied two chapters in Science and completed five questions in Physics.
                UnknownGuy completed 8 pages in History.
                """;

        ParseMessageResponseDto res = parser.parseMessage(
                msg, LocalDate.of(2026, 12, 27), null, roster, Set.of()
        );

        assertEquals(3, res.records().size());

        ParsedStudentRecordDto sub = res.records().get(0);
        assertEquals(subarshanId, sub.matchedStudentId());
        assertEquals("Algebra", sub.activities().getFirst().topic());
        assertEquals(20, sub.activities().getFirst().quantity());

        ParsedStudentRecordDto arjun = res.records().get(1);
        assertEquals(StudentMatchStatus.AMBIGUOUS, arjun.matchStatus());
        assertNull(arjun.matchedStudentId());
        assertEquals(2, arjun.ambiguousCandidates().size());
        assertTrue(arjun.needsReview());
        assertEquals(2, arjun.activities().get(0).quantity());
        assertEquals("chapters", arjun.activities().get(0).unit());
        assertEquals("Physics", arjun.activities().get(1).subject());
        assertEquals(5, arjun.activities().get(1).quantity());
        assertEquals("questions", arjun.activities().get(1).unit());

        ParsedStudentRecordDto unknown = res.records().get(2);
        assertEquals(StudentMatchStatus.UNMATCHED, unknown.matchStatus());
        assertNull(unknown.matchedStudentId());
        assertTrue(unknown.needsReview());
    }

    @Test
    void formatsParentDailyStudyMessagesInEnglishAndTanglishWithoutMixingUnits() {
        String previewEn = parser.formatParentDailyStudyMessage(
                "Subarshan",
                LocalDate.of(2026, 12, 27),
                "en",
                "Apex Tuition",
                List.of(
                        new DailyStudyActivity("Mathematics", "Algebra", 20, "sums", null, null, null, null),
                        new DailyStudyActivity("Science", "Chapter 5", 10, "questions", null, null, null, null)
                ),
                null,
                null,
                "Revise formulas",
                "Good progress today."
        );
        assertNotNull(previewEn);
        assertTrue(previewEn.contains("Student: Subarshan"));
        assertTrue(previewEn.contains("- Algebra: 20 sums"));
        assertTrue(previewEn.contains("- Chapter 5: 10 questions"));
        assertTrue(previewEn.contains("Good progress today."));

        String previewTanglish = parser.formatParentDailyStudyMessage(
                "Priya Devi",
                LocalDate.of(2026, 12, 27),
                "tanglish",
                "Apex Tuition",
                List.of(new DailyStudyActivity("English", "Grammar", 10, "exercises", null, null, null, null)),
                null,
                null,
                null,
                null
        );
        assertTrue(previewTanglish.contains("Maanavar: Priya Devi"));
        assertTrue(previewTanglish.contains("- Grammar: 10 exercises"));
    }
}
