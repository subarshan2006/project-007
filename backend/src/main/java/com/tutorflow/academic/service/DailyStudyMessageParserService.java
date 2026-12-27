package com.tutorflow.academic.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.academic.domain.DailyStudyActivity;
import com.tutorflow.academic.service.DailyStudyDtos.AudioTranscriptionResponseDto;
import com.tutorflow.academic.service.DailyStudyDtos.CandidateMatchDto;
import com.tutorflow.academic.service.DailyStudyDtos.ParseMessageResponseDto;
import com.tutorflow.academic.service.DailyStudyDtos.ParsedStudentRecordDto;
import com.tutorflow.academic.service.DailyStudyDtos.StudentMatchStatus;
import com.tutorflow.common.config.AiProperties;
import com.tutorflow.notification.service.TamilTranslationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

/**
 * Parses natural-language tutor study updates (English, Tamil, Tanglish) and audio recordings into
 * structured per-student Daily Study records using AI when configured with a deterministic NLP fallback.
 * Never invents missing quantities or correct-answer counts, and verifies matches strictly against
 * the authorised student roster.
 */
@Service
public class DailyStudyMessageParserService {

    private static final Logger log = LoggerFactory.getLogger(DailyStudyMessageParserService.class);
    private static final DateTimeFormatter PRETTY_DATE = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH);

    private static final Map<String, Integer> NUMBER_WORDS = Map.ofEntries(
            Map.entry("one", 1), Map.entry("two", 2), Map.entry("three", 3), Map.entry("four", 4),
            Map.entry("five", 5), Map.entry("six", 6), Map.entry("seven", 7), Map.entry("eight", 8),
            Map.entry("nine", 9), Map.entry("ten", 10), Map.entry("eleven", 11), Map.entry("twelve", 12),
            Map.entry("thirteen", 13), Map.entry("fourteen", 14), Map.entry("fifteen", 15),
            Map.entry("sixteen", 16), Map.entry("seventeen", 17), Map.entry("eighteen", 18),
            Map.entry("nineteen", 19), Map.entry("twenty", 20), Map.entry("twenty-five", 25),
            Map.entry("thirty", 30), Map.entry("forty", 40), Map.entry("fifty", 50),
            Map.entry("oru", 1), Map.entry("rendu", 2), Map.entry("moonu", 3), Map.entry("naalu", 4),
            Map.entry("anju", 5), Map.entry("aaru", 6), Map.entry("ezhu", 7), Map.entry("ettu", 8),
            Map.entry("onbadhu", 9), Map.entry("paththu", 10)
    );

    private static final Map<String, String> SUBJECT_ALIASES = Map.ofEntries(
            Map.entry("math", "Mathematics"),
            Map.entry("maths", "Mathematics"),
            Map.entry("mathematics", "Mathematics"),
            Map.entry("kanakku", "Mathematics"),
            Map.entry("கணக்கு", "Mathematics"),
            Map.entry("கணிதம்", "Mathematics"),
            Map.entry("science", "Science"),
            Map.entry("ariviyal", "Science"),
            Map.entry("அறிவியல்", "Science"),
            Map.entry("physics", "Physics"),
            Map.entry("iyarpial", "Physics"),
            Map.entry("இயற்பியல்", "Physics"),
            Map.entry("chemistry", "Chemistry"),
            Map.entry("வேதியியல்", "Chemistry"),
            Map.entry("biology", "Biology"),
            Map.entry("botany", "Botany"),
            Map.entry("zoology", "Zoology"),
            Map.entry("english", "English"),
            Map.entry("ஆங்கிலம்", "English"),
            Map.entry("tamil", "Tamil"),
            Map.entry("தமிழ்", "Tamil"),
            Map.entry("social", "Social Science"),
            Map.entry("social science", "Social Science"),
            Map.entry("history", "History"),
            Map.entry("geography", "Geography"),
            Map.entry("computer", "Computer Science"),
            Map.entry("computer science", "Computer Science"),
            Map.entry("accountancy", "Accountancy"),
            Map.entry("commerce", "Commerce"),
            Map.entry("economics", "Economics")
    );

    private static final Map<String, String> TOPIC_TO_SUBJECT = Map.ofEntries(
            Map.entry("algebra", "Mathematics"),
            Map.entry("trigonometry", "Mathematics"),
            Map.entry("geometry", "Mathematics"),
            Map.entry("mensuration", "Mathematics"),
            Map.entry("quadratic", "Mathematics"),
            Map.entry("calculus", "Mathematics"),
            Map.entry("probability", "Mathematics"),
            Map.entry("matrices", "Mathematics"),
            Map.entry("grammar", "English"),
            Map.entry("comprehension", "English"),
            Map.entry("essay", "English"),
            Map.entry("mechanics", "Physics"),
            Map.entry("optics", "Physics"),
            Map.entry("electricity", "Physics"),
            Map.entry("organic", "Chemistry"),
            Map.entry("periodic table", "Chemistry")
    );

    private static final Map<String, String> UNIT_ALIASES = Map.ofEntries(
            Map.entry("sum", "sums"), Map.entry("sums", "sums"), Map.entry("கணக்குகள்", "sums"),
            Map.entry("problem", "problems"), Map.entry("problems", "problems"),
            Map.entry("question", "questions"), Map.entry("questions", "questions"),
            Map.entry("ques", "questions"), Map.entry("q", "questions"), Map.entry("கேள்வி", "questions"),
            Map.entry("கேள்விகள்", "questions"),
            Map.entry("chapter", "chapters"), Map.entry("chapters", "chapters"),
            Map.entry("paadam", "chapters"), Map.entry("பாடம்", "chapters"),
            Map.entry("page", "pages"), Map.entry("pages", "pages"),
            Map.entry("pakam", "pages"), Map.entry("பக்கம்", "pages"),
            Map.entry("exercise", "exercises"), Map.entry("exercises", "exercises"),
            Map.entry("ex", "exercises"),
            Map.entry("topic", "topics"), Map.entry("topics", "topics"),
            Map.entry("worksheet", "worksheets"), Map.entry("worksheets", "worksheets"),
            Map.entry("lesson", "lessons"), Map.entry("lessons", "lessons")
    );

    private static final Pattern RANGE_PATTERN = Pattern.compile(
            "(?i)\\b(\\d+)\\s*(?:to|-)\\s*(\\d+)\\b"
    );
    private static final Pattern FRACTION_PATTERN = Pattern.compile(
            "(?i)\\b(\\d+)\\s*/\\s*(\\d+)\\s*(sums?|problems?|questions?|exercises?|pages?|chapters?|worksheets?|lessons?|topics?)?"
    );
    private static final Pattern QTY_UNIT_PATTERN = Pattern.compile(
            "(?i)\\b(\\d+|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|twenty|twenty-five|thirty|forty|fifty|oru|rendu|moonu|naalu|anju|aaru|ezhu|ettu|onbadhu|paththu)\\s+"
                    + "(sums?|problems?|questions?|ques|chapters?|pages?|exercises?|topics?|worksheets?|lessons?|paadam|pakam|கணக்குகள்|கேள்விகள்|கேள்வி|பாடம்|பக்கம்)\\b"
    );
    private static final Pattern CORRECT_PATTERN = Pattern.compile(
            "(?i)\\b(\\d+)\\s*(?:correct|right|scored)\\b"
    );
    private static final Pattern PENDING_PATTERN = Pattern.compile(
            "(?i)(\\d+\\s+(?:sums?|questions?|problems?|pages?|exercises?)\\s+pending|pending\\s*[:\\-]?\\s*[^,;\\.]+)"
    );
    private static final Pattern HOMEWORK_PATTERN = Pattern.compile(
            "(?i)(?:homework|hw|வீட்டுப்பாடம்)\\s*[:\\-]?\\s*([^;\\n]+)"
    );
    private static final Pattern CHAPTER_NUMBER_PATTERN = Pattern.compile(
            "(?i)\\b(chapter|unit|lesson|ex|exercise)\\s+([\\d\\.]+)"
    );

    private final AiProperties aiProperties;
    private final TamilTranslationService tamilTranslationService;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public DailyStudyMessageParserService(
            AiProperties aiProperties,
            TamilTranslationService tamilTranslationService,
            RestClient.Builder restClientBuilder,
            ObjectMapper objectMapper
    ) {
        this(aiProperties, tamilTranslationService, restClientBuilder.build(), objectMapper);
    }

    public DailyStudyMessageParserService(
            AiProperties aiProperties,
            TamilTranslationService tamilTranslationService,
            RestClient restClient,
            ObjectMapper objectMapper
    ) {
        this.aiProperties = aiProperties;
        this.tamilTranslationService = tamilTranslationService;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
    }

    public record AuthorizedStudentCandidate(
            UUID studentId,
            String fullName,
            String admissionNumber,
            String preferredLanguage
    ) {
    }

    public ParseMessageResponseDto parseMessage(
            String messageText,
            LocalDate date,
            String defaultSubject,
            List<AuthorizedStudentCandidate> authorizedRoster,
            Set<UUID> preferredBatchStudentIds
    ) {
        if (!StringUtils.hasText(messageText)) {
            return new ParseMessageResponseDto("DETERMINISTIC_NLP", date, "Enter a study message to extract records.", List.of());
        }

        String trimmed = messageText.trim();
        if (aiProperties != null && aiProperties.isGeminiConfigured()) {
            try {
                ParseMessageResponseDto aiResult = parseWithGemini(trimmed, date, defaultSubject, authorizedRoster, preferredBatchStudentIds);
                if (aiResult != null && !aiResult.records().isEmpty()) {
                    return aiResult;
                }
            } catch (Exception ex) {
                log.warn("Gemini Daily Study message extraction failed, falling back to deterministic NLP: {}", ex.getMessage());
            }
        }

        return parseDeterministically(trimmed, date, defaultSubject, authorizedRoster, preferredBatchStudentIds, null);
    }

    public AudioTranscriptionResponseDto transcribeAudio(byte[] audioBytes, String mimeType, String languageHint) {
        if (audioBytes == null || audioBytes.length == 0) {
            return new AudioTranscriptionResponseDto("MANUAL_FALLBACK", "", languageHint, "Recorded audio clip is empty.");
        }
        if (aiProperties == null || !aiProperties.isGeminiConfigured()) {
            return new AudioTranscriptionResponseDto(
                    "MANUAL_FALLBACK",
                    "",
                    languageHint,
                    "AI voice transcription key is not configured. Speak using browser Speech-to-Text or edit the transcript box directly."
            );
        }

        try {
            String effectiveMime = StringUtils.hasText(mimeType) ? mimeType : "audio/webm";
            String langNote = StringUtils.hasText(languageHint) ? languageHint : "English, Tamil, or Tanglish";
            String prompt = """
                    Transcribe this tuition teacher's voice note verbatim.
                    Expected language(s): %s.
                    Preserve student names, subject names, chapter numbers, quantities, and units accurately.
                    Return ONLY strict JSON:
                    {"transcript": "...", "detectedLanguage": "en|ta|tanglish"}
                    """.formatted(langNote);

            String b64 = Base64.getEncoder().encodeToString(audioBytes);
            Map<String, Object> body = Map.of(
                    "contents", List.of(Map.of("parts", List.of(
                            Map.of("text", prompt),
                            Map.of("inline_data", Map.of("mime_type", effectiveMime, "data", b64))
                    ))),
                    "generationConfig", Map.of("temperature", 0.0, "responseMimeType", "application/json")
            );
            String url = aiProperties.resolvedBaseUrl()
                    + "/models/" + aiProperties.resolvedModel()
                    + ":generateContent?key=" + aiProperties.geminiApiKey().trim();

            ResponseEntity<JsonNode> resp = restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toEntity(JsonNode.class);

            String rawJson = extractGeminiText(resp.getBody());
            JsonNode parsed = objectMapper.readTree(stripJsonFences(rawJson));
            String transcript = parsed.path("transcript").asText("").trim();
            String detected = parsed.path("detectedLanguage").asText(StringUtils.hasText(languageHint) ? languageHint : "en");
            return new AudioTranscriptionResponseDto("AI_AUDIO", transcript, detected, null);
        } catch (Exception ex) {
            log.warn("Gemini audio transcription failed: {}", ex.getMessage());
            return new AudioTranscriptionResponseDto(
                    "MANUAL_FALLBACK",
                    "",
                    languageHint,
                    "Voice transcription service unavailable (" + ex.getMessage() + "). Use live dictation or type transcript below."
            );
        }
    }

    public String formatParentDailyStudyMessage(
            String studentName,
            LocalDate date,
            String preferredLanguage,
            String centreName,
            List<DailyStudyActivity> activities,
            String fallbackTopics,
            String fallbackCovered,
            String homework,
            String remarks
    ) {
        String lang = normalizeLang(preferredLanguage);
        String formattedDate = date != null ? date.format(PRETTY_DATE) : "";
        String safeCentre = StringUtils.hasText(centreName) ? centreName.trim() : "TutorFlow Centre";

        Map<String, List<DailyStudyActivity>> bySubject = new LinkedHashMap<>();
        if (activities != null) {
            for (DailyStudyActivity a : activities) {
                if (a == null) continue;
                String subj = StringUtils.hasText(a.subject()) ? a.subject().trim() : "General Studies";
                bySubject.computeIfAbsent(subj, k -> new ArrayList<>()).add(a);
            }
        }

        StringBuilder sb = new StringBuilder();
        if ("ta".equals(lang)) {
            sb.append("இன்றைய கல்வி முன்னேற்றம்\n\n");
            sb.append("மாணவர்: ").append(studentName).append("\n");
            if (StringUtils.hasText(formattedDate)) {
                sb.append("தேதி: ").append(formattedDate).append("\n");
            }
            if (bySubject.isEmpty()) {
                String taTopics = translateSafe(fallbackTopics);
                String taCovered = translateSafe(fallbackCovered);
                if (StringUtils.hasText(taTopics)) {
                    sb.append("\nதலைப்புகள்: ").append(taTopics).append("\n");
                }
                if (StringUtils.hasText(taCovered)) {
                    sb.append("நடத்தப்பட்டவை: ").append(taCovered).append("\n");
                }
            } else {
                for (Map.Entry<String, List<DailyStudyActivity>> entry : bySubject.entrySet()) {
                    sb.append("\n").append(translateSafe(entry.getKey())).append("\n");
                    for (DailyStudyActivity act : entry.getValue()) {
                        sb.append("- ").append(formatActivityBulletTamil(act)).append("\n");
                    }
                }
            }
            if (StringUtils.hasText(homework)) {
                sb.append("\nவீட்டுப்பாடம்: ").append(translateSafe(homework.trim())).append("\n");
            }
            if (StringUtils.hasText(remarks)) {
                sb.append("\nஆசிரியர் குறிப்பு:\n").append(translateSafe(remarks.trim())).append("\n");
            }
            sb.append("\nநன்றி,\n").append(safeCentre);
            return sb.toString().trim();
        }

        if ("tanglish".equals(lang)) {
            sb.append("Inraiya Padippu Thagaval\n\n");
            sb.append("Maanavar: ").append(studentName).append("\n");
            if (StringUtils.hasText(formattedDate)) {
                sb.append("Thethi: ").append(formattedDate).append("\n");
            }
            appendEnglishOrTanglishActivities(sb, bySubject, fallbackTopics, fallbackCovered);
            if (StringUtils.hasText(homework)) {
                sb.append("\nVeetuppaadam (Homework): ").append(homework.trim()).append("\n");
            }
            if (StringUtils.hasText(remarks)) {
                sb.append("\nAasiriyar Kurippu:\n").append(remarks.trim()).append("\n");
            }
            sb.append("\nNandri,\n").append(safeCentre);
            return sb.toString().trim();
        }

        // Default English format
        sb.append("Today's Study Update\n\n");
        sb.append("Student: ").append(studentName).append("\n");
        if (StringUtils.hasText(formattedDate)) {
            sb.append("Date: ").append(formattedDate).append("\n");
        }
        appendEnglishOrTanglishActivities(sb, bySubject, fallbackTopics, fallbackCovered);
        if (StringUtils.hasText(homework)) {
            sb.append("\nHomework:\n").append(homework.trim()).append("\n");
        }
        if (StringUtils.hasText(remarks)) {
            sb.append("\nTutor Remarks:\n").append(remarks.trim()).append("\n");
        }
        sb.append("\nThank you,\n").append(safeCentre);
        return sb.toString().trim();
    }

    private void appendEnglishOrTanglishActivities(
            StringBuilder sb,
            Map<String, List<DailyStudyActivity>> bySubject,
            String fallbackTopics,
            String fallbackCovered
    ) {
        if (bySubject.isEmpty()) {
            if (StringUtils.hasText(fallbackTopics)) {
                sb.append("\n").append(fallbackTopics.trim());
                if (StringUtils.hasText(fallbackCovered)) {
                    sb.append("\n- ").append(fallbackCovered.trim());
                }
                sb.append("\n");
            } else if (StringUtils.hasText(fallbackCovered)) {
                sb.append("\n- ").append(fallbackCovered.trim()).append("\n");
            }
            return;
        }
        for (Map.Entry<String, List<DailyStudyActivity>> entry : bySubject.entrySet()) {
            sb.append("\n").append(entry.getKey()).append("\n");
            for (DailyStudyActivity act : entry.getValue()) {
                sb.append("- ").append(formatActivityBulletEnglish(act)).append("\n");
            }
        }
    }

    private String formatActivityBulletEnglish(DailyStudyActivity act) {
        String topic = StringUtils.hasText(act.topic()) ? act.topic().trim() : "Practice";
        StringBuilder b = new StringBuilder(topic);
        if (act.quantity() != null) {
            b.append(": ").append(act.quantity());
            if (StringUtils.hasText(act.unit())) {
                b.append(" ").append(act.unit().trim());
            }
            if (act.assignedQuantity() != null && !act.assignedQuantity().equals(act.quantity())) {
                b.append(" (out of ").append(act.assignedQuantity()).append(")");
            }
        } else if (StringUtils.hasText(act.unit())) {
            b.append(": ").append(act.unit().trim());
        }
        if (act.correctAnswers() != null) {
            b.append(" [").append(act.correctAnswers()).append(" correct]");
        }
        if (StringUtils.hasText(act.pendingWork())) {
            b.append(" — Pending: ").append(act.pendingWork().trim());
        }
        return b.toString();
    }

    private String formatActivityBulletTamil(DailyStudyActivity act) {
        String topic = StringUtils.hasText(act.topic()) ? translateSafe(act.topic().trim()) : "பயிற்சி";
        StringBuilder b = new StringBuilder(topic);
        if (act.quantity() != null) {
            b.append(": ").append(act.quantity());
            if (StringUtils.hasText(act.unit())) {
                b.append(" ").append(translateUnitToTamil(act.unit().trim()));
            }
        }
        if (act.correctAnswers() != null) {
            b.append(" (சரியானவை: ").append(act.correctAnswers()).append(")");
        }
        if (StringUtils.hasText(act.pendingWork())) {
            b.append(" — மீதம்: ").append(translateSafe(act.pendingWork().trim()));
        }
        return b.toString();
    }

    private String translateSafe(String text) {
        if (!StringUtils.hasText(text)) {
            return "";
        }
        if (tamilTranslationService == null) {
            return text.trim();
        }
        try {
            return tamilTranslationService.translateToTamil(text.trim());
        } catch (Exception ex) {
            return text.trim();
        }
    }

    private static String translateUnitToTamil(String unit) {
        return switch (unit.toLowerCase(Locale.ROOT)) {
            case "sums", "sum", "problems", "problem" -> "கணக்குகள்";
            case "questions", "question" -> "கேள்விகள்";
            case "chapters", "chapter", "lessons", "lesson" -> "பாடங்கள்";
            case "pages", "page" -> "பக்கங்கள்";
            case "exercises", "exercise" -> "பயிற்சிகள்";
            default -> unit;
        };
    }

    private ParseMessageResponseDto parseWithGemini(
            String messageText,
            LocalDate date,
            String defaultSubject,
            List<AuthorizedStudentCandidate> authorizedRoster,
            Set<UUID> preferredBatchStudentIds
    ) throws Exception {
        String prompt = """
                You extract daily study logs written by a tuition teacher (in English, Tamil, or Tanglish).
                CRITICAL RULES:
                1. Never invent missing numbers or details.
                2. If the tutor says "completed 20 sums", set "quantity": 20, "unit": "sums", and MUST set "correctAnswers": null unless exact correct count is explicitly stated.
                3. If a single student studied multiple subjects or topics, return each in "activities".
                4. Preserve original student name spelling in "studentName".
                5. Return ONLY strict JSON:
                {
                  "students": [
                    {
                      "studentName": "...",
                      "remarks": null,
                      "homework": null,
                      "activities": [
                        {
                          "subject": "Mathematics",
                          "topic": "Algebra",
                          "quantity": 20,
                          "unit": "sums",
                          "correctAnswers": null,
                          "assignedQuantity": null,
                          "pendingWork": null,
                          "homework": null
                        }
                      ]
                    }
                  ]
                }

                Default subject context (only use when subject is unstated): %s
                Message:
                %s
                """.formatted(StringUtils.hasText(defaultSubject) ? defaultSubject : "None", messageText);

        Map<String, Object> body = Map.of(
                "contents", List.of(Map.of("parts", List.of(Map.of("text", prompt)))),
                "generationConfig", Map.of("temperature", 0.0, "responseMimeType", "application/json")
        );

        String url = aiProperties.resolvedBaseUrl()
                + "/models/" + aiProperties.resolvedModel()
                + ":generateContent?key=" + aiProperties.geminiApiKey().trim();

        ResponseEntity<JsonNode> resp = restClient.post()
                .uri(url)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .toEntity(JsonNode.class);

        String rawJson = extractGeminiText(resp.getBody());
        if (!StringUtils.hasText(rawJson)) {
            return null;
        }
        JsonNode root = objectMapper.readTree(stripJsonFences(rawJson));
        JsonNode studentsNode = root.path("students");
        if (!studentsNode.isArray() || studentsNode.isEmpty()) {
            return null;
        }

        List<ParsedStudentRecordDto> out = new ArrayList<>();
        for (JsonNode sNode : studentsNode) {
            String rawName = sNode.path("studentName").asText("").trim();
            if (!StringUtils.hasText(rawName)) continue;

            List<DailyStudyActivity> acts = new ArrayList<>();
            for (JsonNode aNode : sNode.path("activities")) {
                String subj = normalizeSubject(aNode.path("subject").asText(""), defaultSubject, aNode.path("topic").asText(""));
                String topic = aNode.path("topic").asText("").trim();
                Integer qty = aNode.hasNonNull("quantity") && aNode.path("quantity").isNumber()
                        ? aNode.path("quantity").asInt() : null;
                String unit = normalizeUnit(aNode.path("unit").asText(""));
                Integer correct = aNode.hasNonNull("correctAnswers") && aNode.path("correctAnswers").isNumber()
                        ? aNode.path("correctAnswers").asInt() : null;
                Integer assigned = aNode.hasNonNull("assignedQuantity") && aNode.path("assignedQuantity").isNumber()
                        ? aNode.path("assignedQuantity").asInt() : null;
                String pending = nullableText(aNode.path("pendingWork").asText(null));
                String actHw = nullableText(aNode.path("homework").asText(null));
                acts.add(new DailyStudyActivity(
                        subj,
                        StringUtils.hasText(topic) ? topic : "General Practice",
                        qty,
                        unit,
                        correct,
                        assigned,
                        pending,
                        actHw
                ));
            }

            if (!acts.isEmpty()) {
                out.add(buildParsedRecord(
                        rawName,
                        acts,
                        nullableText(sNode.path("homework").asText(null)),
                        nullableText(sNode.path("remarks").asText(null)),
                        authorizedRoster,
                        preferredBatchStudentIds,
                        BigDecimal.valueOf(0.90)
                ));
            }
        }
        return new ParseMessageResponseDto("AI_NLP", date, null, out);
    }

    ParseMessageResponseDto parseDeterministically(
            String messageText,
            LocalDate date,
            String defaultSubject,
            List<AuthorizedStudentCandidate> authorizedRoster,
            Set<UUID> preferredBatchStudentIds,
            String warning
    ) {
        List<String> blocks = splitStudentBlocks(messageText);
        // Merge blocks that appear to continue the previous student (e.g., indented lines or explicit activity lines without a leading name)
        Map<String, StudentAccumulator> grouped = new LinkedHashMap<>();
        String lastStudentKey = null;

        for (String block : blocks) {
            if (!StringUtils.hasText(block)) continue;
            ParsedLineName split = extractLeadingStudentName(block, authorizedRoster);
            String candidateName = split.studentName();
            String remainder = split.remainder();

            if (!StringUtils.hasText(candidateName) && lastStudentKey != null) {
                StudentAccumulator prev = grouped.get(lastStudentKey);
                parseActivitiesIntoAccumulator(block, defaultSubject, prev);
                continue;
            }

            String key = candidateName.toLowerCase(Locale.ROOT);
            StudentAccumulator acc = grouped.computeIfAbsent(key, k -> new StudentAccumulator(candidateName));
            parseActivitiesIntoAccumulator(remainder, defaultSubject, acc);
            lastStudentKey = key;
        }

        List<ParsedStudentRecordDto> records = new ArrayList<>();
        for (StudentAccumulator acc : grouped.values()) {
            records.add(buildParsedRecord(
                    acc.studentName,
                    acc.activities,
                    acc.homework,
                    acc.remarks,
                    authorizedRoster,
                    preferredBatchStudentIds,
                    BigDecimal.valueOf(0.84)
            ));
        }

        return new ParseMessageResponseDto("DETERMINISTIC_NLP", date, warning, records);
    }

    private ParsedStudentRecordDto buildParsedRecord(
            String rawName,
            List<DailyStudyActivity> activities,
            String homework,
            String remarks,
            List<AuthorizedStudentCandidate> authorizedRoster,
            Set<UUID> preferredBatchStudentIds,
            BigDecimal baseConfidence
    ) {
        MatchDecision match = matchAuthorizedStudent(rawName, authorizedRoster, preferredBatchStudentIds);
        List<String> warnings = new ArrayList<>();
        if (match.status() == StudentMatchStatus.AMBIGUOUS) {
            warnings.add("Multiple students match '" + rawName + "'. Select the exact student before saving.");
        } else if (match.status() == StudentMatchStatus.UNMATCHED) {
            warnings.add("Student '" + rawName + "' not found in authorised roster.");
        }

        List<DailyStudyActivity> cleanActivities = activities.isEmpty()
                ? List.of(new DailyStudyActivity("General Studies", "Classwork", null, null, null, null, null, homework))
                : activities;

        for (DailyStudyActivity a : cleanActivities) {
            if (a.quantity() == null && !StringUtils.hasText(a.topic())) {
                warnings.add("Incomplete activity detected; review subject, topic, and quantity.");
                break;
            }
        }

        boolean needsReview = match.status() != StudentMatchStatus.MATCHED || !warnings.isEmpty();

        String summaryTopics = buildSummaryTopics(cleanActivities);
        String summaryCovered = buildSummaryCovered(cleanActivities);

        return new ParsedStudentRecordDto(
                rawName,
                match.matched() != null ? match.matched().studentId() : null,
                match.matched() != null ? match.matched().fullName() : null,
                match.matched() != null ? normalizeLang(match.matched().preferredLanguage()) : "en",
                match.status(),
                match.confidence().min(baseConfidence).setScale(2, RoundingMode.HALF_UP),
                match.ambiguousCandidates(),
                cleanActivities,
                remarks,
                homework,
                summaryTopics,
                summaryCovered,
                needsReview,
                warnings
        );
    }

    private List<String> splitStudentBlocks(String raw) {
        String normalized = raw.replace("\r\n", "\n").replace("\r", "\n");
        String[] rawLines = normalized.split("\n+");
        List<String> out = new ArrayList<>();
        for (String line : rawLines) {
            String trimmed = line.trim();
            if (!StringUtils.hasText(trimmed)) continue;
            // Split multiple sentences on the same line when a period/semicolon starts another sentence
            String[] sentences = trimmed.split("\\s*;\\s*|(?<=\\.)\\s+(?=[\\p{L}])");
            for (String s : sentences) {
                String st = s.trim();
                if (st.endsWith(".")) {
                    st = st.substring(0, st.length() - 1).trim();
                }
                if (StringUtils.hasText(st)) {
                    out.add(st);
                }
            }
        }
        return out;
    }

    private record ParsedLineName(String studentName, String remainder) {
    }

    private ParsedLineName extractLeadingStudentName(String line, List<AuthorizedStudentCandidate> roster) {
        String trimmed = line.trim();
        // Pattern 1: Delimited with -, :, | e.g. "Subarshan - Maths - Algebra - 20 sums"
        Matcher delim = Pattern.compile("^([^\\-:|]+?)\\s*[\\-:|]\\s*(.+)$").matcher(trimmed);
        if (delim.matches()) {
            String head = delim.group(1).trim();
            // Strip leading "Today" if present
            head = head.replaceFirst("(?i)^(?:today|yesterday|inru)\\s+", "").trim();
            if (!looksLikeSubjectOrNumber(head) && head.split("\\s+").length <= 4) {
                return new ParsedLineName(head, delim.group(2).trim());
            }
        }

        // Pattern 2: Known verb split ("Subarshan completed ...", "Arjun studied ...")
        String cleaned = trimmed.replaceFirst("(?i)^(?:today|yesterday|inru)\\s*,?\\s+", "");
        Matcher verbSplit = Pattern.compile(
                "^(.*?)\\s+(?i)(?:completed|finished|did|studied|practiced|practised|solved|revised|wrote|learned|learnt|read|got|scored|mudichan|mudichaar|padichan|padithaar|முடித்தார்|முடித்தான்|படித்தார்|படித்தான்)\\b\\s*(.*)$"
        ).matcher(cleaned);
        if (verbSplit.matches()) {
            String potentialName = verbSplit.group(1).trim();
            if (StringUtils.hasText(potentialName) && potentialName.split("\\s+").length <= 4 && !looksLikeSubjectOrNumber(potentialName)) {
                return new ParsedLineName(potentialName, verbSplit.group(2).trim());
            }
        }

        // Pattern 3: Match leading known student name from roster ("Subarshan Maths 20 sums, Physics 10 questions")
        if (roster != null && !roster.isEmpty()) {
            String lower = cleaned.toLowerCase(Locale.ROOT);
            String bestName = null;
            int bestLen = 0;
            for (AuthorizedStudentCandidate cand : roster) {
                String full = cand.fullName().trim();
                String fullLower = full.toLowerCase(Locale.ROOT);
                String firstLower = fullLower.split("\\s+")[0];
                if (lower.startsWith(fullLower + " ") || lower.equals(fullLower)) {
                    if (full.length() > bestLen) {
                        bestName = cleaned.substring(0, full.length()).trim();
                        bestLen = full.length();
                    }
                } else if (firstLower.length() >= 3 && (lower.startsWith(firstLower + " ") || lower.equals(firstLower))) {
                    if (firstLower.length() > bestLen) {
                        bestName = cleaned.substring(0, firstLower.length()).trim();
                        bestLen = firstLower.length();
                    }
                }
            }
            if (bestName != null) {
                String rest = cleaned.substring(bestLen).replaceFirst("^[,:\\-\\s]+", "").trim();
                return new ParsedLineName(bestName, rest);
            }
        }

        // Fallback: first token as name if followed by a known subject
        String[] tokens = cleaned.split("\\s+", 2);
        if (tokens.length == 2 && !looksLikeSubjectOrNumber(tokens[0])) {
            return new ParsedLineName(tokens[0].replaceAll("[,:]$", ""), tokens[1].trim());
        }
        return new ParsedLineName("", cleaned);
    }

    private void parseActivitiesIntoAccumulator(String text, String defaultSubject, StudentAccumulator acc) {
        if (!StringUtils.hasText(text)) return;

        String working = text.trim();
        Matcher hwMatch = HOMEWORK_PATTERN.matcher(working);
        if (hwMatch.find()) {
            String hw = hwMatch.group(1).trim();
            if (StringUtils.hasText(hw)) {
                acc.homework = StringUtils.hasText(acc.homework) ? acc.homework + "; " + hw : hw;
            }
            working = (working.substring(0, hwMatch.start()) + " " + working.substring(hwMatch.end())).trim();
        }

        if (working.toLowerCase(Locale.ROOT).startsWith("remark:") || working.toLowerCase(Locale.ROOT).startsWith("remarks:")) {
            String r = working.replaceFirst("(?i)^remarks?\\s*:\\s*", "").trim();
            acc.remarks = StringUtils.hasText(acc.remarks) ? acc.remarks + " " + r : r;
            return;
        }

        // Handle dash-delimited segment: "Maths - Algebra - 20 sums" or "Maths - Algebra - 20 sums | Science - Chapter 5 - 10 questions"
        String[] pipeSegments = working.split("\\s*\\|\\s*");
        for (String pipeSeg : pipeSegments) {
            if (pipeSeg.contains(" - ")) {
                DailyStudyActivity dashed = parseDashClause(pipeSeg, defaultSubject);
                if (dashed != null) {
                    acc.activities.add(dashed);
                    continue;
                }
            }
            // Split multi-activity clauses separated by " and ", ",", Tamil/Tanglish connectors
            String[] clauses = pipeSeg.split("\\s*(?:,|\\band\\b|\\bmarrum\\b|மற்றும்)\\s*");
            String inheritedSubject = defaultSubject;
            for (String clause : clauses) {
                String c = clause.trim();
                if (!StringUtils.hasText(c)) continue;
                DailyStudyActivity parsed = parseNaturalClause(c, inheritedSubject);
                if (parsed != null) {
                    if (StringUtils.hasText(parsed.subject()) && !"General Studies".equals(parsed.subject())) {
                        inheritedSubject = parsed.subject();
                    }
                    acc.activities.add(parsed);
                }
            }
        }
    }

    private DailyStudyActivity parseDashClause(String clause, String defaultSubject) {
        String[] parts = clause.split("\\s*-\\s*");
        if (parts.length < 2) {
            return parseNaturalClause(clause, defaultSubject);
        }
        String subj = null;
        String topic = null;
        Integer qty = null;
        String unit = null;
        Integer correct = null;
        Integer assigned = null;

        for (String rawPart : parts) {
            String p = rawPart.trim();
            if (!StringUtils.hasText(p)) continue;

            QtyResult q = extractQuantityAndUnit(p);
            if (q != null) {
                qty = q.quantity();
                unit = q.unit();
                assigned = q.assignedQuantity();
                correct = q.correctAnswers();
                // Remaining topic inside quantity segment if any
                String left = stripQuantityTokens(p);
                if (StringUtils.hasText(left) && topic == null) {
                    topic = left;
                }
            } else if (subj == null && findSubjectToken(p) != null) {
                subj = findSubjectToken(p);
            } else if (topic == null) {
                topic = p;
            } else if (subj == null) {
                subj = p;
            }
        }

        subj = normalizeSubject(subj, defaultSubject, topic);
        if (!StringUtils.hasText(topic)) {
            topic = StringUtils.hasText(unit) ? capitalize(unit) : "General Practice";
        }
        return new DailyStudyActivity(subj, topic, qty, unit, correct, assigned, null, null);
    }

    private DailyStudyActivity parseNaturalClause(String clause, String defaultSubject) {
        // Strip leading filler verbs if clause started after "and completed ..."
        String c = clause.replaceFirst(
                "(?i)^(?:completed|finished|did|studied|practiced|practised|solved|revised|wrote|learned|learnt|read|in)\\s+",
                ""
        ).trim();

        String subject = findSubjectInText(c);
        QtyResult q = extractQuantityAndUnit(c);

        String pending = null;
        Matcher pendingMatcher = PENDING_PATTERN.matcher(c);
        if (pendingMatcher.find()) {
            pending = pendingMatcher.group(1).trim();
        }

        String cleanedForTopic = c;
        if (subject != null) {
            cleanedForTopic = removeSubjectWords(cleanedForTopic);
        }
        cleanedForTopic = stripQuantityTokens(cleanedForTopic);
        if (pending != null) {
            cleanedForTopic = cleanedForTopic.replace(pending, "").trim();
        }

        // Preserve explicit "Chapter 5" / "Exercise 3.2" if matched
        Matcher chapMatcher = CHAPTER_NUMBER_PATTERN.matcher(c);
        String explicitChapterTopic = null;
        if (chapMatcher.find()) {
            String kind = capitalize(chapMatcher.group(1));
            if ("Ex".equalsIgnoreCase(kind)) kind = "Exercise";
            explicitChapterTopic = kind + " " + chapMatcher.group(2);
        }

        cleanedForTopic = cleanedForTopic
                .replaceAll("(?i)\\b(?:in|of|on|from|for|today|about|exercises?|sums?|problems?|questions?|chapters?|pages?|lessons?|worksheets?|topics?|mudichan|mudichaar|padichan|padithaar|மற்றும்)\\b", " ")
                .replaceAll("\\s+", " ")
                .replaceAll("^[\\s,\\-:]+|[\\s,\\-:]+$", "")
                .trim();

        String topic = StringUtils.hasText(explicitChapterTopic)
                ? explicitChapterTopic
                : (StringUtils.hasText(cleanedForTopic) ? capitalizeWords(cleanedForTopic)
                : (q != null && StringUtils.hasText(q.unit()) ? capitalize(q.unit()) : "General Practice"));

        String resolvedSubject = normalizeSubject(subject, defaultSubject, topic + " " + c);

        return new DailyStudyActivity(
                resolvedSubject,
                topic,
                q != null ? q.quantity() : null,
                q != null ? q.unit() : null,
                q != null ? q.correctAnswers() : null,
                q != null ? q.assignedQuantity() : null,
                pending,
                null
        );
    }

    private record QtyResult(Integer quantity, String unit, Integer correctAnswers, Integer assignedQuantity) {
    }

    private QtyResult extractQuantityAndUnit(String text) {
        Integer correct = null;
        Matcher corrM = CORRECT_PATTERN.matcher(text);
        if (corrM.find()) {
            correct = Integer.parseInt(corrM.group(1));
        }

        // Fraction like 18/20 sums
        Matcher fracM = FRACTION_PATTERN.matcher(text);
        if (fracM.find()) {
            int num = Integer.parseInt(fracM.group(1));
            int den = Integer.parseInt(fracM.group(2));
            String u = StringUtils.hasText(fracM.group(3)) ? normalizeUnit(fracM.group(3)) : "questions";
            return new QtyResult(num, u, correct, den);
        }

        // Range like "exercises 1 to 10" or "sums 5-14"
        Matcher rangeM = RANGE_PATTERN.matcher(text);
        if (rangeM.find()) {
            int start = Integer.parseInt(rangeM.group(1));
            int end = Integer.parseInt(rangeM.group(2));
            if (end >= start) {
                int count = end - start + 1;
                String inferredUnit = inferUnitNearText(text);
                return new QtyResult(count, inferredUnit != null ? inferredUnit : "exercises", correct, null);
            }
        }

        Matcher qm = QTY_UNIT_PATTERN.matcher(text);
        if (qm.find()) {
            Integer qty = parseNumberOrWord(qm.group(1));
            String unit = normalizeUnit(qm.group(2));
            return new QtyResult(qty, unit, correct, null);
        }

        // Tamil/Tanglish trailing order like "paadam 2" or "chapter 3" -> note "chapter 5" is topic, not necessarily 5 chapters!
        return null;
    }

    private String inferUnitNearText(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, String> entry : UNIT_ALIASES.entrySet()) {
            if (lower.matches(".*\\b" + Pattern.quote(entry.getKey()) + "\\b.*")) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static String stripQuantityTokens(String text) {
        String out = FRACTION_PATTERN.matcher(text).replaceAll(" ");
        out = RANGE_PATTERN.matcher(out).replaceAll(" ");
        out = QTY_UNIT_PATTERN.matcher(out).replaceAll(" ");
        out = CORRECT_PATTERN.matcher(out).replaceAll(" ");
        return out.replaceAll("\\s+", " ").trim();
    }

    private static Integer parseNumberOrWord(String token) {
        if (!StringUtils.hasText(token)) return null;
        String t = token.trim().toLowerCase(Locale.ROOT);
        try {
            return Integer.parseInt(t);
        } catch (NumberFormatException ignored) {
            return NUMBER_WORDS.get(t);
        }
    }

    private static String findSubjectToken(String text) {
        if (!StringUtils.hasText(text)) return null;
        return SUBJECT_ALIASES.get(text.trim().toLowerCase(Locale.ROOT));
    }

    private static String findSubjectInText(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        // Check multi-word subjects first
        if (lower.contains("computer science")) return "Computer Science";
        if (lower.contains("social science")) return "Social Science";
        for (Map.Entry<String, String> e : SUBJECT_ALIASES.entrySet()) {
            String key = e.getKey();
            if (key.chars().anyMatch(ch -> ch > 127)) {
                if (lower.contains(key)) return e.getValue();
            } else if (Pattern.compile("(?i)\\b" + Pattern.quote(key) + "\\b").matcher(lower).find()) {
                return e.getValue();
            }
        }
        return null;
    }

    private static String removeSubjectWords(String text) {
        String out = text;
        for (String alias : SUBJECT_ALIASES.keySet()) {
            if (alias.chars().anyMatch(ch -> ch > 127)) {
                out = out.replace(alias, " ");
            } else {
                out = out.replaceAll("(?i)\\b" + Pattern.quote(alias) + "\\b", " ");
            }
        }
        return out.replaceAll("\\s+", " ").trim();
    }

    private static String normalizeSubject(String explicit, String defaultSubject, String topicContext) {
        if (StringUtils.hasText(explicit)) {
            String mapped = SUBJECT_ALIASES.get(explicit.trim().toLowerCase(Locale.ROOT));
            return mapped != null ? mapped : capitalizeWords(explicit.trim());
        }
        if (StringUtils.hasText(topicContext)) {
            String lowerTopic = topicContext.toLowerCase(Locale.ROOT);
            for (Map.Entry<String, String> e : TOPIC_TO_SUBJECT.entrySet()) {
                if (lowerTopic.contains(e.getKey())) {
                    return e.getValue();
                }
            }
        }
        if (StringUtils.hasText(defaultSubject)) {
            return defaultSubject.trim();
        }
        if (StringUtils.hasText(topicContext) && topicContext.toLowerCase(Locale.ROOT).contains("sum")) {
            return "Mathematics";
        }
        return "General Studies";
    }

    private static String normalizeUnit(String raw) {
        if (!StringUtils.hasText(raw)) return null;
        String mapped = UNIT_ALIASES.get(raw.trim().toLowerCase(Locale.ROOT));
        return mapped != null ? mapped : raw.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean looksLikeSubjectOrNumber(String s) {
        String lower = s.trim().toLowerCase(Locale.ROOT);
        return SUBJECT_ALIASES.containsKey(lower) || lower.matches("\\d+");
    }

    private record MatchDecision(
            StudentMatchStatus status,
            AuthorizedStudentCandidate matched,
            BigDecimal confidence,
            List<CandidateMatchDto> ambiguousCandidates
    ) {
    }

    private MatchDecision matchAuthorizedStudent(
            String rawName,
            List<AuthorizedStudentCandidate> roster,
            Set<UUID> preferredBatchIds
    ) {
        if (!StringUtils.hasText(rawName) || roster == null || roster.isEmpty()) {
            return new MatchDecision(StudentMatchStatus.UNMATCHED, null, BigDecimal.ZERO, List.of());
        }

        String normQuery = normalizeName(rawName);
        List<ScoredCandidate> exactMatches = new ArrayList<>();
        List<ScoredCandidate> firstWordMatches = new ArrayList<>();
        List<ScoredCandidate> fuzzyMatches = new ArrayList<>();

        for (AuthorizedStudentCandidate cand : roster) {
            String normFull = normalizeName(cand.fullName());
            String firstWord = normFull.split("\\s+")[0];
            boolean inBatch = preferredBatchIds != null && preferredBatchIds.contains(cand.studentId());

            if (normFull.equals(normQuery)) {
                exactMatches.add(new ScoredCandidate(cand, 1.0, inBatch));
            } else if (firstWord.equals(normQuery) || (normQuery.length() >= 3 && firstWord.startsWith(normQuery))) {
                firstWordMatches.add(new ScoredCandidate(cand, 0.92, inBatch));
            } else if (normFull.contains(normQuery) && normQuery.length() >= 3) {
                fuzzyMatches.add(new ScoredCandidate(cand, 0.80, inBatch));
            } else {
                double sim = similarity(normQuery, normFull);
                double firstSim = similarity(normQuery, firstWord);
                double best = Math.max(sim, firstSim);
                if (best >= 0.72) {
                    fuzzyMatches.add(new ScoredCandidate(cand, best, inBatch));
                }
            }
        }

        if (exactMatches.size() == 1) {
            AuthorizedStudentCandidate c = exactMatches.getFirst().candidate();
            return new MatchDecision(StudentMatchStatus.MATCHED, c, BigDecimal.valueOf(1.00), List.of());
        }
        if (exactMatches.size() > 1) {
            return ambiguousDecision(exactMatches);
        }

        if (!firstWordMatches.isEmpty()) {
            if (firstWordMatches.size() == 1) {
                return new MatchDecision(StudentMatchStatus.MATCHED, firstWordMatches.getFirst().candidate(), BigDecimal.valueOf(0.92), List.of());
            }
            // Prefer exact single match inside active batch if only one in-batch student shares the first name
            List<ScoredCandidate> batchFiltered = firstWordMatches.stream().filter(ScoredCandidate::inPreferredBatch).toList();
            if (batchFiltered.size() == 1 && firstWordMatches.size() == 1) {
                return new MatchDecision(StudentMatchStatus.MATCHED, batchFiltered.getFirst().candidate(), BigDecimal.valueOf(0.92), List.of());
            }
            return ambiguousDecision(firstWordMatches);
        }

        if (!fuzzyMatches.isEmpty()) {
            fuzzyMatches.sort((a, b) -> Double.compare(b.score(), a.score()));
            double top = fuzzyMatches.getFirst().score();
            List<ScoredCandidate> nearTop = fuzzyMatches.stream()
                    .filter(m -> top - m.score() <= 0.08)
                    .toList();
            if (nearTop.size() > 1) {
                return ambiguousDecision(nearTop);
            }
            return new MatchDecision(
                    StudentMatchStatus.MATCHED,
                    fuzzyMatches.getFirst().candidate(),
                    BigDecimal.valueOf(fuzzyMatches.getFirst().score()),
                    List.of()
            );
        }

        return new MatchDecision(StudentMatchStatus.UNMATCHED, null, BigDecimal.ZERO, List.of());
    }

    private MatchDecision ambiguousDecision(List<ScoredCandidate> candidates) {
        List<CandidateMatchDto> dtos = candidates.stream()
                .map(s -> new CandidateMatchDto(
                        s.candidate().studentId(),
                        s.candidate().fullName(),
                        s.candidate().admissionNumber(),
                        normalizeLang(s.candidate().preferredLanguage())
                ))
                .toList();
        return new MatchDecision(StudentMatchStatus.AMBIGUOUS, null, BigDecimal.valueOf(0.55), dtos);
    }

    private record ScoredCandidate(AuthorizedStudentCandidate candidate, double score, boolean inPreferredBatch) {
    }

    private static String normalizeName(String input) {
        return input == null ? "" : input.trim().toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{Nd}\\s]", " ").replaceAll("\\s+", " ");
    }

    private static double similarity(String a, String b) {
        if (!StringUtils.hasText(a) || !StringUtils.hasText(b)) return 0.0;
        if (a.equals(b)) return 1.0;
        int maxLen = Math.max(a.length(), b.length());
        int dist = levenshtein(a, b);
        return Math.max(0.0, 1.0 - (double) dist / maxLen);
    }

    private static int levenshtein(String s1, String s2) {
        int[] prev = new int[s2.length() + 1];
        for (int j = 0; j <= s2.length(); j++) prev[j] = j;
        for (int i = 1; i <= s1.length(); i++) {
            int[] curr = new int[s2.length() + 1];
            curr[0] = i;
            for (int j = 1; j <= s2.length(); j++) {
                int cost = s1.charAt(i - 1) == s2.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            prev = curr;
        }
        return prev[s2.length()];
    }

    public static String buildSummaryTopics(List<DailyStudyActivity> activities) {
        if (activities == null || activities.isEmpty()) return "Class Study";
        Set<String> parts = new LinkedHashSet<>();
        for (DailyStudyActivity a : activities) {
            if (a == null) continue;
            if (StringUtils.hasText(a.subject()) && StringUtils.hasText(a.topic())) {
                parts.add(a.subject().trim() + " - " + a.topic().trim());
            } else if (StringUtils.hasText(a.topic())) {
                parts.add(a.topic().trim());
            } else if (StringUtils.hasText(a.subject())) {
                parts.add(a.subject().trim());
            }
        }
        String joined = String.join(", ", parts);
        return joined.length() > 480 ? joined.substring(0, 480) : (StringUtils.hasText(joined) ? joined : "Class Study");
    }

    public static String buildSummaryCovered(List<DailyStudyActivity> activities) {
        if (activities == null || activities.isEmpty()) return "Daily study recorded";
        List<String> parts = new ArrayList<>();
        for (DailyStudyActivity a : activities) {
            if (a == null) continue;
            StringBuilder b = new StringBuilder();
            if (StringUtils.hasText(a.topic())) {
                b.append(a.topic().trim());
            }
            if (a.quantity() != null) {
                b.append(": ").append(a.quantity());
                if (StringUtils.hasText(a.unit())) {
                    b.append(" ").append(a.unit().trim());
                }
            }
            if (a.correctAnswers() != null) {
                b.append(" (").append(a.correctAnswers()).append(" correct)");
            }
            if (StringUtils.hasText(a.pendingWork())) {
                b.append(" [").append(a.pendingWork().trim()).append("]");
            }
            if (!b.isEmpty()) {
                parts.add(b.toString());
            }
        }
        return parts.isEmpty() ? "Daily study recorded" : String.join("; ", parts);
    }

    private static String normalizeLang(String lang) {
        if (!StringUtils.hasText(lang)) return "en";
        String l = lang.trim().toLowerCase(Locale.ROOT);
        if (l.startsWith("ta") && !l.equals("tanglish")) return "ta";
        if (l.equals("tanglish")) return "tanglish";
        return "en";
    }

    private static String nullableText(String s) {
        return StringUtils.hasText(s) && !"null".equalsIgnoreCase(s.trim()) ? s.trim() : null;
    }

    private static String capitalize(String s) {
        if (!StringUtils.hasText(s)) return s;
        String t = s.trim();
        return Character.toUpperCase(t.charAt(0)) + t.substring(1).toLowerCase(Locale.ROOT);
    }

    private static String capitalizeWords(String s) {
        if (!StringUtils.hasText(s)) return s;
        String[] words = s.trim().split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String w : words) {
            if (w.isEmpty()) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return sb.toString();
    }

    private static String extractGeminiText(JsonNode root) {
        if (root == null) return null;
        return root.path("candidates").path(0).path("content").path("parts").path(0).path("text").asText(null);
    }

    private static String stripJsonFences(String raw) {
        if (raw == null) return "";
        String t = raw.trim();
        if (t.startsWith("```json")) t = t.substring(7);
        else if (t.startsWith("```")) t = t.substring(3);
        if (t.endsWith("```")) t = t.substring(0, t.length() - 3);
        return t.trim();
    }

    private static final class StudentAccumulator {
        final String studentName;
        final List<DailyStudyActivity> activities = new ArrayList<>();
        String homework;
        String remarks;

        StudentAccumulator(String studentName) {
            this.studentName = studentName;
        }
    }
}
