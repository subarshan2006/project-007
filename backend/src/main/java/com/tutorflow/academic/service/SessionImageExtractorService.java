package com.tutorflow.academic.service;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.academic.domain.DailyStudyActivity;
import com.tutorflow.academic.service.DailyStudyDtos.CandidateMatchDto;
import com.tutorflow.common.config.AiProperties;
import com.tutorflow.common.config.TranslationProperties;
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
 * Extracts student name, topics, and session covered from uploaded handwritten sheet images
 * using Gemini Vision when configured (with safe offline fallback and fuzzy student name matching).
 */
@Service
public class SessionImageExtractorService {

    private static final Logger log = LoggerFactory.getLogger(SessionImageExtractorService.class);

    private final AiProperties aiProperties;
    private final TranslationProperties translationProperties;
    private final TamilTranslationService tamilTranslationService;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public SessionImageExtractorService(
            AiProperties aiProperties,
            TranslationProperties translationProperties,
            TamilTranslationService tamilTranslationService,
            RestClient.Builder restClientBuilder,
            ObjectMapper objectMapper
    ) {
        this(aiProperties, translationProperties, tamilTranslationService, restClientBuilder.build(), objectMapper);
    }

    SessionImageExtractorService(
            AiProperties aiProperties,
            TranslationProperties translationProperties,
            TamilTranslationService tamilTranslationService,
            RestClient restClient,
            ObjectMapper objectMapper
    ) {
        this.aiProperties = aiProperties;
        this.translationProperties = translationProperties;
        this.tamilTranslationService = tamilTranslationService;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
    }

    public record UploadedPage(byte[] bytes, String mimeType, String fileName, int pageNumber) {
    }

    public ExtractionResult extractFromPages(
            List<UploadedPage> pages,
            List<StudentCandidate> allStudents,
            Set<UUID> preferredBatchStudentIds
    ) {
        if (pages == null || pages.isEmpty()) {
            return new ExtractionResult("MANUAL_REVIEW", "No pages uploaded.", List.of(), 0, false, null, List.of());
        }
        if (pages.size() == 1) {
            UploadedPage p = pages.getFirst();
            ExtractionResult single = extractSinglePage(p.bytes(), p.mimeType(), p.pageNumber(), allStudents, preferredBatchStudentIds);
            return new ExtractionResult(
                    single.extractionMode(),
                    single.warning(),
                    single.rows(),
                    1,
                    false,
                    null,
                    List.of(computeSha256Hex(p.bytes()))
            );
        }

        List<ExtractedRow> combined = new ArrayList<>();
        Set<String> seenKeys = new LinkedHashSet<>();
        List<String> warnings = new ArrayList<>();
        List<String> hashes = new ArrayList<>(pages.size());
        String mode = "MANUAL_REVIEW";

        for (UploadedPage p : pages) {
            hashes.add(computeSha256Hex(p.bytes()));
            ExtractionResult pageRes = extractSinglePage(p.bytes(), p.mimeType(), p.pageNumber(), allStudents, preferredBatchStudentIds);
            if ("AI_VISION".equals(pageRes.extractionMode()) || ("LOCAL_TESSERACT".equals(pageRes.extractionMode()) && "MANUAL_REVIEW".equals(mode))) {
                mode = pageRes.extractionMode();
            }
            if (StringUtils.hasText(pageRes.warning())) {
                warnings.add("Page " + p.pageNumber() + ": " + pageRes.warning());
            }
            for (ExtractedRow row : pageRes.rows()) {
                String dedupKey = (row.matchedStudentId() != null ? row.matchedStudentId().toString() : normalizeName(row.extractedStudentName()))
                        + "|" + normalizeName(row.topics()) + "|" + normalizeName(row.sessionCovered());
                if (seenKeys.add(dedupKey)) {
                    combined.add(row);
                }
            }
        }
        String joinedWarn = warnings.isEmpty() ? null : String.join(" ", warnings);
        return new ExtractionResult(mode, joinedWarn, combined, pages.size(), false, null, hashes);
    }

    public ExtractionResult extractFromImage(
            byte[] imageBytes,
            String mimeType,
            List<StudentCandidate> allStudents,
            Set<UUID> preferredBatchStudentIds
    ) {
        return extractSinglePage(imageBytes, mimeType, 1, allStudents, preferredBatchStudentIds);
    }

    private ExtractionResult extractSinglePage(
            byte[] imageBytes,
            String mimeType,
            int pageNumber,
            List<StudentCandidate> allStudents,
            Set<UUID> preferredBatchStudentIds
    ) {
        if (!aiProperties.isGeminiConfigured()) {
            if (mimeType != null && mimeType.equalsIgnoreCase("application/pdf")) {
                return buildFallbackResult(
                        allStudents,
                        preferredBatchStudentIds,
                        "MANUAL_REVIEW",
                        "PDF multi-page scanning uses AI Vision when Gemini API is configured. Review and enter or select rows manually below."
                );
            }
            return extractWithLocalTesseract(imageBytes, mimeType, pageNumber, allStudents, preferredBatchStudentIds);
        }

        try {
            String studentHints = allStudents.stream()
                    .filter(s -> preferredBatchStudentIds == null || preferredBatchStudentIds.isEmpty()
                            || preferredBatchStudentIds.contains(s.studentId()))
                    .map(StudentCandidate::fullName)
                    .limit(80)
                    .reduce((a, b) -> a + ", " + b)
                    .orElse("");

            String prompt = """
                    You are reading a photo or PDF of a tuition centre handwritten or register study sheet where rows list:
                    1. Student Name (or Admission ID)
                    2. Subject(s) and Topics
                    3. Quantity & Unit completed (e.g., 20 sums, 10 questions, 2 chapters, 5 exercises)

                    Known active student names in this batch/centre: [%s]

                    CRITICAL:
                    - Never invent numbers or correctAnswers counts unless explicitly written on the sheet.
                    - Preserve ambiguous or unclear handwriting with lower confidence (< 0.70).
                    - Return natural Tamil translations for topics and sessionCovered when possible.
                    Return ONLY strict JSON matching this schema (no markdown fences):
                    {
                      "rows": [
                        {
                          "studentName": "string",
                          "topics": "string",
                          "sessionCovered": "string",
                          "tamilTopics": "string",
                          "tamilSessionCovered": "string",
                          "confidence": 0.90,
                          "activities": [
                            {
                              "subject": "Mathematics",
                              "topic": "Algebra",
                              "quantity": 20,
                              "unit": "sums",
                              "correctAnswers": null
                            }
                          ]
                        }
                      ]
                    }
                    """.formatted(studentHints);

            String base64 = Base64.getEncoder().encodeToString(imageBytes);
            String resolvedMime = StringUtils.hasText(mimeType) ? mimeType : "image/jpeg";

            Map<String, Object> body = Map.of(
                    "contents", List.of(Map.of(
                            "parts", List.of(
                                    Map.of("text", prompt),
                                    Map.of("inlineData", Map.of(
                                            "mimeType", resolvedMime,
                                            "data", base64
                                    ))
                            )
                    )),
                    "generationConfig", Map.of(
                            "temperature", 0.1,
                            "responseMimeType", "application/json"
                    )
            );

            String url = aiProperties.resolvedBaseUrl()
                    + "/models/" + aiProperties.resolvedModel()
                    + ":generateContent?key=" + aiProperties.geminiApiKey().trim();

            ResponseEntity<JsonNode> response = restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toEntity(JsonNode.class);

            String rawJson = extractGeminiText(response.getBody());
            if (!StringUtils.hasText(rawJson)) {
                return buildFallbackResult(
                        allStudents, preferredBatchStudentIds, "MANUAL_REVIEW",
                        "AI Vision returned empty text; please verify and enter rows manually."
                );
            }

            JsonNode parsed = objectMapper.readTree(stripJsonFences(rawJson));
            JsonNode rowsNode = parsed.path("rows");
            if (!rowsNode.isArray() || rowsNode.isEmpty()) {
                return buildFallbackResult(
                        allStudents, preferredBatchStudentIds, "MANUAL_REVIEW",
                        "No student rows were detected in the image; please review and add rows manually."
                );
            }

            List<ExtractedRow> rows = new ArrayList<>();
            for (JsonNode r : rowsNode) {
                String rawName = r.path("studentName").asText("").trim();
                String topics = r.path("topics").asText("").trim();
                String covered = r.path("sessionCovered").asText("").trim();
                String taTopics = r.path("tamilTopics").asText("").trim();
                String taCovered = r.path("tamilSessionCovered").asText("").trim();
                double conf = r.has("confidence") ? r.path("confidence").asDouble(0.85) : 0.85;

                List<DailyStudyActivity> activities = new ArrayList<>();
                JsonNode actArr = r.path("activities");
                if (actArr.isArray()) {
                    for (JsonNode an : actArr) {
                        Integer qty = an.hasNonNull("quantity") && an.path("quantity").isNumber() ? an.path("quantity").asInt() : null;
                        Integer corr = an.hasNonNull("correctAnswers") && an.path("correctAnswers").isNumber() ? an.path("correctAnswers").asInt() : null;
                        activities.add(new DailyStudyActivity(
                                an.path("subject").asText("General Studies"),
                                an.path("topic").asText(StringUtils.hasText(topics) ? topics : "Classwork"),
                                qty,
                                an.path("unit").isMissingNode() || an.path("unit").isNull() ? null : an.path("unit").asText(null),
                                corr,
                                null,
                                null,
                                null
                        ));
                    }
                }
                if (activities.isEmpty()) {
                    activities = parseActivitiesFallback(topics, covered);
                }

                DetailedMatchResult match = matchStudentDetailed(rawName, allStudents, preferredBatchStudentIds);
                boolean lowConf = conf < 0.78 || match.ambiguous() || match.student() == null;
                rows.add(new ExtractedRow(
                        rawName,
                        match.student() != null ? match.student().studentId() : null,
                        match.student() != null ? match.student().fullName() : null,
                        match.student() != null ? match.student().preferredLanguage() : "en",
                        BigDecimal.valueOf(Math.min(Math.max(conf, 0.0), 1.0)).setScale(2, RoundingMode.HALF_UP),
                        BigDecimal.valueOf(match.score()).setScale(2, RoundingMode.HALF_UP),
                        topics,
                        covered,
                        StringUtils.hasText(taTopics) ? taTopics : null,
                        StringUtils.hasText(taCovered) ? taCovered : null,
                        pageNumber,
                        lowConf,
                        match.ambiguousCandidates(),
                        activities
                ));
            }
            return new ExtractionResult("AI_VISION", null, rows);
        } catch (Exception ex) {
            log.warn("Gemini Vision session sheet extraction failed, falling back to manual review", ex);
            return buildFallbackResult(
                    allStudents,
                    preferredBatchStudentIds,
                    "MANUAL_REVIEW",
                    "Could not reach AI Vision extractor (" + ex.getMessage() + "). Fill or edit rows manually."
            );
        }
    }

    public TamilTranslation translateToTamilIfConfigured(String topics, String sessionCovered) {
        if (!aiProperties.isGeminiConfigured()) {
            return new TamilTranslation(null, null);
        }
        if (!StringUtils.hasText(topics) && !StringUtils.hasText(sessionCovered)) {
            return new TamilTranslation(null, null);
        }
        try {
            String prompt = """
                    Translate the following tuition class topics and session summary into clear, polite Tamil for parents.
                    Keep technical terms/numbers accurate. Return ONLY strict JSON:
                    {"tamilTopics":"...", "tamilSessionCovered":"..."}

                    Topics: %s
                    Session Covered: %s
                    """.formatted(topics != null ? topics : "", sessionCovered != null ? sessionCovered : "");

            Map<String, Object> body = Map.of(
                    "contents", List.of(Map.of("parts", List.of(Map.of("text", prompt)))),
                    "generationConfig", Map.of("temperature", 0.1, "responseMimeType", "application/json")
            );
            String url = aiProperties.resolvedBaseUrl()
                    + "/models/" + aiProperties.resolvedModel()
                    + ":generateContent?key=" + aiProperties.geminiApiKey().trim();
            ResponseEntity<JsonNode> response = restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toEntity(JsonNode.class);
            String rawJson = extractGeminiText(response.getBody());
            if (!StringUtils.hasText(rawJson)) {
                return new TamilTranslation(null, null);
            }
            JsonNode parsed = objectMapper.readTree(stripJsonFences(rawJson));
            String taTopics = parsed.path("tamilTopics").asText("").trim();
            String taCovered = parsed.path("tamilSessionCovered").asText("").trim();
            return new TamilTranslation(
                    StringUtils.hasText(taTopics) ? taTopics : null,
                    StringUtils.hasText(taCovered) ? taCovered : null
            );
        } catch (Exception ex) {
            log.debug("Tamil auto-translation skipped: {}", ex.getMessage());
            return new TamilTranslation(null, null);
        }
    }

    private ExtractionResult extractWithLocalTesseract(
            byte[] imageBytes,
            String mimeType,
            int pageNumber,
            List<StudentCandidate> allStudents,
            Set<UUID> preferredBatchStudentIds
    ) {
        if (translationProperties == null || !translationProperties.ocrEnabled()) {
            return buildFallbackResult(
                    allStudents,
                    preferredBatchStudentIds,
                    "MANUAL_REVIEW",
                    "OCR extraction disabled; review and fill student rows below before sending."
            );
        }

        Path tesseractBin = Path.of(translationProperties.resolvedTesseractPath());
        if (!Files.isExecutable(tesseractBin)) {
            return buildFallbackResult(
                    allStudents,
                    preferredBatchStudentIds,
                    "MANUAL_REVIEW",
                    "Local Tesseract binary not found at " + tesseractBin + ". Review and fill rows below."
            );
        }

        String ext = (mimeType != null && mimeType.contains("png")) ? ".png" : ".jpg";
        Path tempImg = null;
        try {
            tempImg = Files.createTempFile("tutorflow-session-sheet-", ext);
            Files.write(tempImg, imageBytes);

            ProcessBuilder pb = new ProcessBuilder(
                    tesseractBin.toString(),
                    tempImg.toString(),
                    "stdout",
                    "--psm",
                    "6"
            );
            pb.redirectErrorStream(false);
            Process proc = pb.start();
            byte[] stdoutBytes = proc.getInputStream().readAllBytes();
            byte[] stderrBytes = proc.getErrorStream().readAllBytes();
            boolean finished = proc.waitFor(15, TimeUnit.SECONDS);
            if (!finished) {
                proc.destroyForcibly();
                return buildFallbackResult(
                        allStudents, preferredBatchStudentIds, "MANUAL_REVIEW",
                        "OCR timed out reading the image. Please fill or edit rows manually."
                );
            }
            if (proc.exitValue() != 0) {
                String errMsg = new String(stderrBytes, StandardCharsets.UTF_8).trim();
                log.warn("Tesseract exited with code {}: {}", proc.exitValue(), errMsg);
                return buildFallbackResult(
                        allStudents, preferredBatchStudentIds, "MANUAL_REVIEW",
                        "Could not read text from image. Please review and fill rows manually."
                );
            }

            String rawOcrText = new String(stdoutBytes, StandardCharsets.UTF_8).trim();
            List<ExtractedRow> parsedRows = parseOcrTextToRows(rawOcrText, allStudents, preferredBatchStudentIds)
                    .stream()
                    .map(r -> new ExtractedRow(
                            r.extractedStudentName(), r.matchedStudentId(), r.matchedStudentName(),
                            r.parentLanguage(), r.ocrConfidence(), r.matchConfidence(),
                            r.topics(), r.sessionCovered(), r.tamilTopics(), r.tamilSessionCovered(),
                            pageNumber, r.lowConfidence(), r.ambiguousCandidates(), r.activities()
                    ))
                    .toList();
            log.info("Local Tesseract OCR extracted {} chars and parsed {} structured row(s)", rawOcrText.length(), parsedRows.size());
            if (parsedRows.isEmpty()) {
                return buildFallbackResult(
                        allStudents, preferredBatchStudentIds, "MANUAL_REVIEW",
                        "No structured rows detected from image text. Review and fill rows below."
                );
            }
            return new ExtractionResult(
                    "LOCAL_TESSERACT",
                    "Extracted " + parsedRows.size() + " row(s) using local Tesseract OCR with automatic Tamil translation. Please review before sending.",
                    parsedRows
            );
        } catch (Exception ex) {
            log.warn("Local Tesseract OCR failed: {}", ex.getMessage());
            return buildFallbackResult(
                    allStudents, preferredBatchStudentIds, "MANUAL_REVIEW",
                    "OCR extraction failed (" + ex.getMessage() + "). Fill or edit rows manually."
            );
        } finally {
            if (tempImg != null) {
                try {
                    Files.deleteIfExists(tempImg);
                } catch (IOException ignored) {
                }
            }
        }
    }

    List<ExtractedRow> parseOcrTextToRows(
            String rawOcrText,
            List<StudentCandidate> allStudents,
            Set<UUID> preferredBatchStudentIds
    ) {
        if (!StringUtils.hasText(rawOcrText)) {
            return List.of();
        }
        String[] lines = rawOcrText.split("\\R");
        List<ExtractedRow> out = new ArrayList<>();

        String blockName = null;
        String blockTopics = null;
        String blockCovered = null;

        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.length() < 3) {
                continue;
            }
            String lower = line.toLowerCase(Locale.ROOT);
            if (lower.startsWith("name:") || lower.startsWith("student:") || lower.startsWith("student name:")) {
                if (StringUtils.hasText(blockName) && (StringUtils.hasText(blockTopics) || StringUtils.hasText(blockCovered))) {
                    out.add(buildExtractedRow(blockName, blockTopics, blockCovered, allStudents, preferredBatchStudentIds));
                }
                blockName = line.substring(line.indexOf(':') + 1).trim();
                blockTopics = null;
                blockCovered = null;
                continue;
            }
            if (lower.startsWith("topic:") || lower.startsWith("topics:")) {
                blockTopics = line.substring(line.indexOf(':') + 1).trim();
                continue;
            }
            if (lower.startsWith("covered:") || lower.startsWith("session:") || lower.startsWith("session covered:")
                    || lower.startsWith("summary:")) {
                blockCovered = line.substring(line.indexOf(':') + 1).trim();
                continue;
            }

            // Tabular delimiter check: "|", ";", tab, " - ", multi-space columns, or 3+ comma columns
            String[] parts = null;
            if (line.contains("|")) {
                parts = line.split("\\|");
            } else if (line.contains("\t")) {
                parts = line.split("\\t+");
            } else if (line.contains(";")) {
                parts = line.split(";");
            } else if (line.contains(" - ")) {
                parts = line.split("\\s+-\\s+");
            } else if (line.matches(".*\\s{2,}.*")) {
                parts = line.split("\\s{2,}");
            } else {
                String[] commaParts = line.split(",");
                if (commaParts.length >= 3) {
                    parts = commaParts;
                }
            }

            if (parts != null && parts.length >= 2) {
                String name = parts[0].trim().replaceAll("^\\d+[.)]\\s*", "");
                String topics = parts[1].trim();
                String covered = parts.length >= 3 ? parts[2].trim() : topics;
                String normalizedHeader = normalizeName(name);
                if (StringUtils.hasText(name)
                        && !"name".equals(normalizedHeader)
                        && !"student".equals(normalizedHeader)
                        && !"student name".equals(normalizedHeader)
                        && !"s no".equals(normalizedHeader)
                        && !"sno".equals(normalizedHeader)
                        && !"sl no".equals(normalizedHeader)) {
                    out.add(buildExtractedRow(name, topics, covered, allStudents, preferredBatchStudentIds));
                }
            }
        }

        if (StringUtils.hasText(blockName) && (StringUtils.hasText(blockTopics) || StringUtils.hasText(blockCovered))) {
            out.add(buildExtractedRow(
                    blockName,
                    StringUtils.hasText(blockTopics) ? blockTopics : "Class Session",
                    StringUtils.hasText(blockCovered) ? blockCovered : blockTopics,
                    allStudents,
                    preferredBatchStudentIds
            ));
        }

        return out;
    }

    private ExtractedRow buildExtractedRow(
            String rawName,
            String topics,
            String covered,
            List<StudentCandidate> allStudents,
            Set<UUID> preferredBatchStudentIds
    ) {
        String safeTopics = StringUtils.hasText(topics) ? topics.trim() : "Class Session";
        String safeCovered = StringUtils.hasText(covered) ? covered.trim() : safeTopics;
        DetailedMatchResult match = matchStudentDetailed(rawName, allStudents, preferredBatchStudentIds);
        String taTopics = tamilTranslationService != null ? tamilTranslationService.translateToTamil(safeTopics) : null;
        String taCovered = tamilTranslationService != null ? tamilTranslationService.translateToTamil(safeCovered) : null;
        List<DailyStudyActivity> acts = parseActivitiesFallback(safeTopics, safeCovered);
        boolean lowConf = match.ambiguous() || match.student() == null || match.score() < 0.72;
        return new ExtractedRow(
                rawName,
                match.student() != null ? match.student().studentId() : null,
                match.student() != null ? match.student().fullName() : null,
                match.student() != null ? match.student().preferredLanguage() : "en",
                BigDecimal.valueOf(0.80).setScale(2, RoundingMode.HALF_UP),
                BigDecimal.valueOf(match.score()).setScale(2, RoundingMode.HALF_UP),
                safeTopics,
                safeCovered,
                taTopics,
                taCovered,
                1,
                lowConf,
                match.ambiguousCandidates(),
                acts
        );
    }

    private static List<DailyStudyActivity> parseActivitiesFallback(String topics, String covered) {
        String combined = (StringUtils.hasText(topics) ? topics : "") + " " + (StringUtils.hasText(covered) ? covered : "");
        Integer qty = null;
        String unit = null;
        Matcher m = Pattern.compile("(?i)\\b(\\d+)\\s+(sums?|questions?|chapters?|pages?|exercises?|problems?|worksheets?|lessons?|topics?)\\b").matcher(combined);
        if (m.find()) {
            qty = Integer.parseInt(m.group(1));
            unit = m.group(2).toLowerCase(Locale.ROOT);
        }
        String subject = "General Studies";
        String lower = combined.toLowerCase(Locale.ROOT);
        if (lower.contains("math") || lower.contains("algebra") || lower.contains("trig") || "sums".equals(unit)) {
            subject = "Mathematics";
        } else if (lower.contains("science") || lower.contains("physics") || lower.contains("chem")) {
            subject = "Science";
        } else if (lower.contains("english") || lower.contains("grammar")) {
            subject = "English";
        } else if (lower.contains("tamil")) {
            subject = "Tamil";
        }
        return List.of(new DailyStudyActivity(
                subject,
                StringUtils.hasText(topics) ? topics.trim() : "Class Session",
                qty,
                unit,
                null,
                null,
                StringUtils.hasText(covered) && !covered.equals(topics) ? covered.trim() : null,
                null
        ));
    }

    private record DetailedMatchResult(
            StudentCandidate student,
            double score,
            boolean ambiguous,
            List<CandidateMatchDto> ambiguousCandidates
    ) {
    }

    static MatchResult matchStudent(
            String rawName,
            List<StudentCandidate> allStudents,
            Set<UUID> preferredBatchStudentIds
    ) {
        DetailedMatchResult d = matchStudentDetailed(rawName, allStudents, preferredBatchStudentIds);
        return new MatchResult(d.student(), d.score());
    }

    private static DetailedMatchResult matchStudentDetailed(
            String rawName,
            List<StudentCandidate> allStudents,
            Set<UUID> preferredBatchStudentIds
    ) {
        if (!StringUtils.hasText(rawName) || allStudents == null || allStudents.isEmpty()) {
            return new DetailedMatchResult(null, 0.0, false, List.of());
        }
        String normQuery = normalizeName(rawName);
        record ScoredCand(StudentCandidate cand, double score) {
        }
        List<ScoredCand> scored = new ArrayList<>();
        for (StudentCandidate candidate : allStudents) {
            String normCandidate = normalizeName(candidate.fullName());
            double sim = similarity(normQuery, normCandidate);
            if (preferredBatchStudentIds != null && preferredBatchStudentIds.contains(candidate.studentId())) {
                sim = Math.min(1.0, sim + 0.08);
            }
            if (sim >= 0.45) {
                scored.add(new ScoredCand(candidate, sim));
            }
        }
        if (scored.isEmpty()) {
            return new DetailedMatchResult(null, 0.0, false, List.of());
        }
        scored.sort((a, b) -> Double.compare(b.score(), a.score()));
        double top = scored.getFirst().score();
        List<ScoredCand> nearTop = scored.stream().filter(s -> top - s.score() <= 0.06 && s.score() >= 0.72).toList();
        if (nearTop.size() > 1) {
            List<CandidateMatchDto> cands = nearTop.stream()
                    .map(s -> new CandidateMatchDto(s.cand().studentId(), s.cand().fullName(), "", s.cand().preferredLanguage()))
                    .toList();
            return new DetailedMatchResult(null, top, true, cands);
        }
        return new DetailedMatchResult(scored.getFirst().cand(), top, false, List.of());
    }

    public static String computeSha256Hex(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return "";
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(bytes);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static ExtractionResult buildFallbackResult(
            List<StudentCandidate> allStudents,
            Set<UUID> preferredBatchStudentIds,
            String mode,
            String warning
    ) {
        List<StudentCandidate> pool = (preferredBatchStudentIds != null && !preferredBatchStudentIds.isEmpty())
                ? allStudents.stream().filter(s -> preferredBatchStudentIds.contains(s.studentId())).toList()
                : allStudents.stream().limit(5).toList();

        List<ExtractedRow> rows = new ArrayList<>();
        for (StudentCandidate s : pool) {
            rows.add(new ExtractedRow(
                    s.fullName(),
                    s.studentId(),
                    s.fullName(),
                    s.preferredLanguage(),
                    BigDecimal.ONE.setScale(2, RoundingMode.HALF_UP),
                    BigDecimal.ONE.setScale(2, RoundingMode.HALF_UP),
                    "",
                    "",
                    null,
                    null
            ));
        }
        return new ExtractionResult(mode, warning, rows);
    }

    private static String extractGeminiText(JsonNode root) {
        if (root == null) return null;
        JsonNode candidates = root.path("candidates");
        if (!candidates.isArray() || candidates.isEmpty()) return null;
        JsonNode parts = candidates.get(0).path("content").path("parts");
        if (!parts.isArray() || parts.isEmpty()) return null;
        return parts.get(0).path("text").asText(null);
    }

    private static String stripJsonFences(String raw) {
        String trimmed = raw.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline > 0) {
                trimmed = trimmed.substring(firstNewline + 1);
            }
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3);
            }
        }
        return trimmed.trim();
    }

    private static String normalizeName(String raw) {
        return raw.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static double similarity(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) return 0.0;
        if (a.equals(b)) return 1.0;
        if (b.contains(a) || a.contains(b)) {
            return 0.88;
        }
        int dist = levenshtein(a, b);
        int maxLen = Math.max(a.length(), b.length());
        return 1.0 - ((double) dist / maxLen);
    }

    private static int levenshtein(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] curr = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            curr[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[b.length()];
    }

    public record StudentCandidate(UUID studentId, String fullName, String preferredLanguage) {
    }

    public record MatchResult(StudentCandidate student, double score) {
    }

    public record ExtractedRow(
            String extractedStudentName,
            UUID matchedStudentId,
            String matchedStudentName,
            String parentLanguage,
            BigDecimal ocrConfidence,
            BigDecimal matchConfidence,
            String topics,
            String sessionCovered,
            String tamilTopics,
            String tamilSessionCovered,
            int pageNumber,
            boolean lowConfidence,
            List<CandidateMatchDto> ambiguousCandidates,
            List<DailyStudyActivity> activities
    ) {
        public ExtractedRow(
                String extractedStudentName,
                UUID matchedStudentId,
                String matchedStudentName,
                String parentLanguage,
                BigDecimal ocrConfidence,
                BigDecimal matchConfidence,
                String topics,
                String sessionCovered,
                String tamilTopics,
                String tamilSessionCovered
        ) {
            this(extractedStudentName, matchedStudentId, matchedStudentName, parentLanguage,
                    ocrConfidence, matchConfidence, topics, sessionCovered, tamilTopics, tamilSessionCovered,
                    1, matchedStudentId == null, List.of(), parseActivitiesFallback(topics, sessionCovered));
        }
    }

    public record ExtractionResult(
            String extractionMode,
            String warning,
            List<ExtractedRow> rows,
            int pageCount,
            boolean duplicateDetected,
            String duplicateNotice,
            List<String> fileHashes
    ) {
        public ExtractionResult(
                String extractionMode,
                String warning,
                List<ExtractedRow> rows
        ) {
            this(extractionMode, warning, rows, 1, false, null, List.of());
        }
    }

    public record TamilTranslation(String tamilTopics, String tamilSessionCovered) {
    }
}
