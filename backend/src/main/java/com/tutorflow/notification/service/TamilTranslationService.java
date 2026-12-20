package com.tutorflow.notification.service;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.common.config.TranslationProperties;
import com.tutorflow.notification.domain.TranslationCache;
import com.tutorflow.notification.repository.TranslationCacheRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Automatic English-to-Tamil translation service requiring zero API keys:
 * 1) Checks in-memory + DB translation cache
 * 2) Checks exact tuition-domain glossary phrases
 * 3) Calls keyless free translation endpoint (when enabled) and caches the result
 * 4) Falls back deterministically to multi-phrase tuition glossary substitution when offline.
 */
@Service
public class TamilTranslationService {

    private static final Logger log = LoggerFactory.getLogger(TamilTranslationService.class);
    private static final String TARGET_TAMIL = "ta";

    private static final Map<String, String> EXACT_GLOSSARY = buildExactGlossary();
    private static final Map<String, String> PHRASE_REPLACEMENTS = buildPhraseReplacements();

    private final TranslationCacheRepository cacheRepository;
    private final TranslationProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate requiresNewTxTemplate;
    private final Map<String, String> hotCache = new ConcurrentHashMap<>();

    @Autowired
    public TamilTranslationService(
            TranslationCacheRepository cacheRepository,
            TranslationProperties properties,
            RestClient.Builder restClientBuilder,
            ObjectMapper objectMapper,
            ObjectProvider<PlatformTransactionManager> transactionManagerProvider
    ) {
        this(
                cacheRepository,
                properties,
                buildTimeoutClient(restClientBuilder, properties),
                objectMapper,
                transactionManagerProvider != null ? transactionManagerProvider.getIfAvailable() : null
        );
    }

    public TamilTranslationService(
            TranslationCacheRepository cacheRepository,
            TranslationProperties properties,
            RestClient.Builder restClientBuilder,
            ObjectMapper objectMapper
    ) {
        this(cacheRepository, properties, buildTimeoutClient(restClientBuilder, properties), objectMapper, null);
    }

    TamilTranslationService(
            TranslationCacheRepository cacheRepository,
            TranslationProperties properties,
            RestClient restClient,
            ObjectMapper objectMapper
    ) {
        this(cacheRepository, properties, restClient, objectMapper, null);
    }

    public TamilTranslationService(
            TranslationCacheRepository cacheRepository,
            TranslationProperties properties,
            RestClient restClient,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager
    ) {
        this.cacheRepository = cacheRepository;
        this.properties = properties;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
        if (transactionManager != null) {
            TransactionTemplate tt = new TransactionTemplate(transactionManager);
            tt.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            this.requiresNewTxTemplate = tt;
        } else {
            this.requiresNewTxTemplate = null;
        }
    }

    private static RestClient buildTimeoutClient(RestClient.Builder builder, TranslationProperties props) {
        SimpleClientHttpRequestFactory rf = new SimpleClientHttpRequestFactory();
        int timeoutMs = props != null ? props.resolvedTimeoutMs() : 3000;
        rf.setConnectTimeout((int) Duration.ofMillis(timeoutMs).toMillis());
        rf.setReadTimeout(timeoutMs);
        return builder.requestFactory(rf).build();
    }

    public String translateToTamil(String rawEnglish) {
        if (!StringUtils.hasText(rawEnglish)) {
            return "";
        }
        String input = rawEnglish.trim();
        if (containsTamilScript(input)) {
            return input;
        }

        String normalizedKey = input.toLowerCase().replaceAll("\\s+", " ");
        String exactGlossary = EXACT_GLOSSARY.get(normalizedKey);
        if (exactGlossary != null) {
            return exactGlossary;
        }

        String hash = sha256Hex(normalizedKey);
        String cachedHot = hotCache.get(hash);
        if (cachedHot != null) {
            return cachedHot;
        }

        Optional<TranslationCache> cachedDb = findCachedInDb(hash);
        if (cachedDb.isPresent() && StringUtils.hasText(cachedDb.get().getTranslatedText())) {
            String val = cachedDb.get().getTranslatedText();
            hotCache.put(hash, val);
            return val;
        }

        if (properties != null && properties.enabled()) {
            String translatedOnline = tryTranslateKeylessOnline(input);
            if (StringUtils.hasText(translatedOnline) && containsTamilScript(translatedOnline)) {
                saveCache(hash, input, translatedOnline, "FREE_TRANSLATE");
                return translatedOnline;
            }
        }

        String glossaryTranslated = applyGlossaryReplacement(input);
        hotCache.put(hash, glossaryTranslated);
        return glossaryTranslated;
    }

    private String tryTranslateKeylessOnline(String text) {
        // 1. Keyless Google GTX endpoint
        try {
            URI uri = UriComponentsBuilder
                    .fromUriString("https://translate.googleapis.com/translate_a/single")
                    .queryParam("client", "gtx")
                    .queryParam("sl", "en")
                    .queryParam("tl", "ta")
                    .queryParam("dt", "t")
                    .queryParam("q", text)
                    .build()
                    .encode(StandardCharsets.UTF_8)
                    .toUri();
            ResponseEntity<JsonNode> res = restClient.get().uri(uri).retrieve().toEntity(JsonNode.class);
            JsonNode root = res.getBody();
            if (root != null && root.isArray() && !root.isEmpty() && root.get(0).isArray()) {
                StringBuilder sb = new StringBuilder();
                for (JsonNode seg : root.get(0)) {
                    if (seg.isArray() && !seg.isEmpty() && seg.get(0).isTextual()) {
                        sb.append(seg.get(0).asText());
                    }
                }
                String out = sb.toString().trim();
                if (StringUtils.hasText(out)) {
                    return out;
                }
            }
        } catch (Exception ex) {
            log.debug("GTX keyless translation unavailable: {}", ex.getMessage());
        }

        // 2. Fallback: MyMemory keyless API
        try {
            URI mmUri = UriComponentsBuilder
                    .fromUriString("https://api.mymemory.translated.net/get")
                    .queryParam("q", text)
                    .queryParam("langpair", "en|ta")
                    .build()
                    .encode(StandardCharsets.UTF_8)
                    .toUri();
            ResponseEntity<JsonNode> res = restClient.get().uri(mmUri).retrieve().toEntity(JsonNode.class);
            JsonNode body = res.getBody();
            if (body != null) {
                String translated = body.path("responseData").path("translatedText").asText("").trim();
                if (StringUtils.hasText(translated) && containsTamilScript(translated)) {
                    return translated;
                }
            }
        } catch (Exception ex) {
            log.debug("MyMemory keyless translation unavailable: {}", ex.getMessage());
        }
        return null;
    }

    private Optional<TranslationCache> findCachedInDb(String hash) {
        try {
            return cacheRepository.findBySourceHashAndTargetLang(hash, TARGET_TAMIL);
        } catch (Exception ex) {
            log.debug("Could not read translation cache row: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    private void saveCache(String hash, String source, String translated, String provider) {
        hotCache.put(hash, translated);
        try {
            if (requiresNewTxTemplate != null) {
                requiresNewTxTemplate.executeWithoutResult(status -> persistCacheRow(hash, source, translated, provider));
            } else {
                persistCacheRow(hash, source, translated, provider);
            }
        } catch (DataIntegrityViolationException ignored) {
            // Safe concurrent insert race
        } catch (Exception ex) {
            log.debug("Could not persist translation cache row: {}", ex.getMessage());
        }
    }

    private void persistCacheRow(String hash, String source, String translated, String provider) {
        TranslationCache entry = new TranslationCache();
        entry.setSourceHash(hash);
        entry.setTargetLang(TARGET_TAMIL);
        entry.setSourceText(source);
        entry.setTranslatedText(translated);
        entry.setProvider(provider);
        cacheRepository.saveAndFlush(entry);
    }

    static String applyGlossaryReplacement(String input) {
        String result = input;
        for (Map.Entry<String, String> e : PHRASE_REPLACEMENTS.entrySet()) {
            Pattern p = Pattern.compile("(?i)\\b" + Pattern.quote(e.getKey()) + "\\b");
            Matcher m = p.matcher(result);
            if (m.find()) {
                result = m.replaceAll(Matcher.quoteReplacement(e.getValue()));
            }
        }
        return result;
    }

    public static boolean containsTamilScript(String text) {
        if (!StringUtils.hasText(text)) return false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '\u0B80' && c <= '\u0BFF') {
                return true;
            }
        }
        return false;
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            return Integer.toHexString(value.hashCode());
        }
    }

    private static Map<String, String> buildExactGlossary() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("quadratic equations", "இருபடிச் சமன்பாடுகள்");
        m.put("trigonometry", "முக்கோணவியல்");
        m.put("algebra", "இயற்கணிதம்");
        m.put("geometry", "வடிவியல்");
        m.put("mensuration", "அளவியல்");
        m.put("calculus", "நுண்கணிதம்");
        m.put("probability", "நிகழ்தகவு");
        m.put("statistics", "புள்ளியியல்");
        m.put("physics", "இயற்பியல்");
        m.put("chemistry", "வேதியியல்");
        m.put("biology", "உயிரியல்");
        m.put("science", "அறிவியல்");
        m.put("mathematics", "கணிதம்");
        m.put("maths", "கணிதம்");
        m.put("english", "ஆங்கிலம்");
        m.put("grammar", "இலக்கணம்");
        m.put("computer science", "கணினி அறிவியல்");
        m.put("social science", "சமூக அறிவியல்");
        return m;
    }

    private static Map<String, String> buildPhraseReplacements() {
        // Ordered longest-first for clean partial replacement offline
        Map<String, String> m = new LinkedHashMap<>();
        m.put("quadratic equations", "இருபடிச் சமன்பாடுகள்");
        m.put("trigonometry basics", "முக்கோணவியல் அடிப்படை");
        m.put("newton's laws", "நியூட்டனின் விதிகள்");
        m.put("newtons laws", "நியூட்டனின் விதிகள்");
        m.put("organic chemistry", "கரிம வேதியியல்");
        m.put("computer science", "கணினி அறிவியல்");
        m.put("social science", "சமூக அறிவியல்");
        m.put("test conducted", "தேர்வு நடத்தப்பட்டது");
        m.put("class test", "வகுப்புத் தேர்வு");
        m.put("trigonometry", "முக்கோணவியல்");
        m.put("mensuration", "அளவியல்");
        m.put("probability", "நிகழ்தகவு");
        m.put("statistics", "புள்ளியியல்");
        m.put("mathematics", "கணிதம்");
        m.put("chemistry", "வேதியியல்");
        m.put("equations", "சமன்பாடுகள்");
        m.put("practiced", "பயிற்சி செய்யப்பட்டது");
        m.put("completed", "முடிக்கப்பட்டது");
        m.put("explained", "விளக்கப்பட்டது");
        m.put("triangles", "முக்கோணங்கள்");
        m.put("geometry", "வடிவியல்");
        m.put("calculus", "நுண்கணிதம்");
        m.put("exercise", "பயிற்சி");
        m.put("homework", "வீட்டுப்பாடம்");
        m.put("revision", "மீள்பார்வை");
        m.put("algebra", "இயற்கணிதம்");
        m.put("physics", "இயற்பியல்");
        m.put("biology", "உயிரியல்");
        m.put("science", "அறிவியல்");
        m.put("grammar", "இலக்கணம்");
        m.put("chapter", "அத்தியாயம்");
        m.put("revised", "மீள்பார்வை செய்யப்பட்டது");
        m.put("solved", "தீர்க்கப்பட்டது");
        m.put("lesson", "பாடம்");
        m.put("topics", "தலைப்புகள்");
        m.put("maths", "கணிதம்");
        m.put("sums", "கணக்குகள்");
        m.put("page", "பக்கம்");
        m.put("test", "தேர்வு");
        m.put("ex", "பயிற்சி");
        return m;
    }
}
