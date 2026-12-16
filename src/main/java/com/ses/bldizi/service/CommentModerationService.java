package com.ses.bldizi.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@SuppressWarnings({"SqlResolve", "SqlNoDataSourceInspection"})
public class CommentModerationService {

    private static final Logger logger = LoggerFactory.getLogger(CommentModerationService.class);

    public static final double STANDARD_CONFIDENCE_THRESHOLD = 0.85;
    public static final double TRUSTED_USER_CONFIDENCE_THRESHOLD = 0.78;
    public static final int TRUSTED_USER_MIN_APPROVED = 10;
    private static final int BATCH_SIZE = 10;

    private static final Set<String> STAFF_ROLES = Set.of("ADMIN", "SUPER_ADMIN", "KURUCU", "GELISTIRICI");
    private static final Set<String> ALLOWED_CATEGORIES = Set.of(
            "NORMAL", "ADMIN_INQUIRY", "PROFANITY_OR_TOXIC", "SPAM_OR_AD", "UNMARKED_SPOILER"
    );

    private static final Pattern LINK_OR_CONTACT_PATTERN = Pattern.compile(
            "(?i)(https?://|www\\.|t\\.me/|discord\\.gg/|wa\\.me/|" +
                    "\\b[a-z0-9][a-z0-9-]{1,30}\\.(com|net|org|tv|me|gg|io|ru|xyz|shop|click|site|online|club|vip)\\b|" +
                    "\\b[\\w.%+-]+@[\\w.-]+\\.[a-z]{2,}\\b|" +
                    "(?:\\+?90\\s*)?(?:0?5\\d{2}[\\s-]?\\d{3}[\\s-]?\\d{2}[\\s-]?\\d{2}))"
    );

    private static final Pattern REPEATED_CHAR_PATTERN = Pattern.compile("(.)\\1{7,}", Pattern.CASE_INSENSITIVE);

    private static final Pattern EXPLICIT_PROFANITY_PATTERN = Pattern.compile(
            "(?i)(?<![a-z0-9])(" +
                    "s[\\W_]*i[\\W_]*k(?:e[\\W_]*r[\\W_]*i[\\W_]*m|i[\\W_]*y[\\W_]*i[\\W_]*m|t[\\W_]*i[\\W_]*r|m[\\W_]*i[\\W_]*s)?" +
                    "|o[\\W_]*r[\\W_]*o[\\W_]*s[\\W_]*p[\\W_]*u" +
                    "|o[\\W_]*[cç](?:u[\\W_]*g[\\W_]*u)?" +
                    "|a[\\W_]*m[\\W_]*k|a[\\W_]*q|m[\\W_]*k" +
                    "|a[\\W_]*m[\\W_]*i[\\W_]*n[\\W_]*a" +
                    "|p[\\W_]*i[\\W_]*[cç]|y[\\W_]*a[\\W_]*r[\\W_]*r?[\\W_]*a[\\W_]*k" +
                    "|p[\\W_]*e[\\W_]*z[\\W_]*e[\\W_]*v[\\W_]*e[\\W_]*n[\\W_]*k" +
                    "|g[\\W_]*[oö][\\W_]*t[\\W_]*v[\\W_]*e[\\W_]*r[\\W_]*e[\\W_]*n" +
                    "|k[\\W_]*a[\\W_]*h[\\W_]*p[\\W_]*e|p[\\W_]*u[\\W_]*[sş][\\W_]*t" +
                    "|fuck(?:ing|er)?|bitch|asshole|motherfucker" +
                    ")(?![a-z0-9])"
    );

    public record PreFilterResult(
            boolean approved,
            String status,
            String reason,
            String note,
            Double confidence
    ) {}

    public record ModerationCandidate(
            UUID id,
            UUID userId,
            UUID contentId,
            String nickname,
            String text,
            boolean spoiler,
            UUID parentId,
            int approvedCount
    ) {}

    public record AiDecision(
            String id,
            String action,
            String category,
            double confidence,
            String reason
    ) {}

    private final JdbcTemplate jdbcTemplate;
    private final BadgeService badgeService;
    private final NotificationService notificationService;
    private final SimpMessagingTemplate messagingTemplate;
    private final WebPushService webPushService;
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    @Value("${gemini.api.key:}")
    private String apiKey;

    @Value("${gemini.api.model:gemini-3.5-flash-lite}")
    private String model;

    @Autowired
    public CommentModerationService(JdbcTemplate jdbcTemplate,
                                    BadgeService badgeService,
                                    NotificationService notificationService,
                                    SimpMessagingTemplate messagingTemplate,
                                    WebPushService webPushService) {
        this(jdbcTemplate, badgeService, notificationService, messagingTemplate, webPushService, createTimeoutRestTemplate());
    }

    public CommentModerationService(JdbcTemplate jdbcTemplate,
                                    BadgeService badgeService,
                                    NotificationService notificationService,
                                    SimpMessagingTemplate messagingTemplate,
                                    WebPushService webPushService,
                                    RestTemplate restTemplate) {
        this.jdbcTemplate = jdbcTemplate;
        this.badgeService = badgeService;
        this.notificationService = notificationService;
        this.messagingTemplate = messagingTemplate;
        this.webPushService = webPushService;
        this.restTemplate = restTemplate;
        this.objectMapper = new ObjectMapper();
    }

    private static RestTemplate createTimeoutRestTemplate() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(20000);
        return new RestTemplate(factory);
    }

    public PreFilterResult evaluatePreFilter(UUID userId, String rawText) {
        if (userId != null) {
            try {
                String role = jdbcTemplate.queryForObject(
                        "SELECT Role FROM Person WHERE ID = ?", String.class, userId.toString());
                if (role != null && STAFF_ROLES.contains(role.trim().toUpperCase(Locale.ROOT))) {
                    return new PreFilterResult(true, "AUTO_APPROVED", "TRUSTED_STAFF",
                            "Yetkili hesap yorumu otomatik onaylandı.", 1.0);
                }
            } catch (Exception ignored) {}
        }

        String text = rawText == null ? "" : rawText.trim();
        if (text.isEmpty()) {
            return new PreFilterResult(false, "PENDING_REVIEW", "SPAM_OR_AD",
                    "Ön filtre: Boş yorum.", 1.0);
        }

        if (LINK_OR_CONTACT_PATTERN.matcher(text).find()) {
            return new PreFilterResult(false, "PENDING_REVIEW", "SPAM_OR_AD",
                    "Ön filtre: Bağlantı, reklam veya iletişim bilgisi tespit edildi.", 0.99);
        }

        if (REPEATED_CHAR_PATTERN.matcher(text).find() || countNonBmpSymbols(text) >= 12) {
            return new PreFilterResult(false, "PENDING_REVIEW", "SPAM_OR_AD",
                    "Ön filtre: Aşırı tekrar eden karakter veya emoji spam deseni.", 0.98);
        }

        if (userId != null) {
            try {
                Integer recentCount = jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM Comments WHERE UserId = ? AND CreatedAt >= DATEADD(SECOND, -60, GETUTCDATE())",
                        Integer.class, userId.toString());
                if (recentCount != null && recentCount >= 3) {
                    return new PreFilterResult(false, "PENDING_REVIEW", "SPAM_OR_AD",
                            "Ön filtre: Son 1 dakikada 3+ yorum gönderildi (flood koruması).", 0.99);
                }

                String normalizedCollapsed = text.replaceAll("\\s+", " ").trim();
                Integer dupCount = jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM Comments WHERE UserId = ? AND CreatedAt >= DATEADD(MINUTE, -10, GETUTCDATE()) AND LOWER(LTRIM(RTRIM(CAST(Text AS NVARCHAR(MAX))))) = LOWER(?)",
                        Integer.class, userId.toString(), normalizedCollapsed);
                if (dupCount != null && dupCount > 0) {
                    return new PreFilterResult(false, "PENDING_REVIEW", "SPAM_OR_AD",
                            "Ön filtre: Kısa süre içinde aynı yorum tekrarlandı.", 0.99);
                }
            } catch (Exception ignored) {}
        }

        if (containsExplicitProfanity(text)) {
            return new PreFilterResult(false, "PENDING_REVIEW", "PROFANITY_OR_TOXIC",
                    "Ön filtre: Açık küfür veya ağır hakaret kalıbı tespit edildi.", 0.99);
        }

        return new PreFilterResult(false, "PENDING_AI", "ANALYZING",
                "Gemini 3.5 Flash-Lite incelemesi bekleniyor...", null);
    }

    static boolean containsExplicitProfanity(String text) {
        if (text == null || text.isBlank()) return false;
        String normalized = normalizeForProfanity(text);
        return EXPLICIT_PROFANITY_PATTERN.matcher(normalized).find();
    }

    private static String normalizeForProfanity(String input) {
        String lower = input.toLowerCase(Locale.forLanguageTag("tr"))
                .replace('ç', 'c')
                .replace('ğ', 'g')
                .replace('ı', 'i')
                .replace('ö', 'o')
                .replace('ş', 's')
                .replace('ü', 'u')
                .replace('0', 'o')
                .replace('1', 'i')
                .replace('3', 'e')
                .replace('4', 'a')
                .replace('5', 's')
                .replace('@', 'a')
                .replace('$', 's');
        String decomposed = Normalizer.normalize(lower, Normalizer.Form.NFD);
        return decomposed.replaceAll("\\p{M}+", "");
    }

    private static int countNonBmpSymbols(String text) {
        int count = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            if (cp >= 0x1F300) count++;
            i += Character.charCount(cp);
        }
        return count;
    }

    @Scheduled(fixedDelay = 10000)
    public void scheduledBatchModeration() {
        try {
            processPendingAiBatch();
        } catch (Exception e) {
            logger.debug("Scheduled BL comment moderation cycle error: {}", e.getMessage());
        }
        try {
            processPendingBldReplyNotifications();
        } catch (Exception e) {
            logger.debug("Scheduled BL reply notification dispatch error: {}", e.getMessage());
        }
    }

    public int processPendingAiBatch() {
        recoverStaleProcessingRows();

        String batchToken = "PROC_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        int claimed = jdbcTemplate.update("""
                UPDATE TOP (%d) Comments WITH (UPDLOCK, READPAST, ROWLOCK)
                SET ModerationStatus = ?, ModeratedAt = GETUTCDATE()
                WHERE ModerationStatus = 'PENDING_AI' AND IsApproved = 0
                  AND (
                      EXISTS (SELECT 1 FROM MovieCategories MC WHERE MC.MovieID = Comments.ContentId AND MC.CategoryID IN (52, 63))
                      OR EXISTS (SELECT 1 FROM Movie M2 WHERE M2.ID = Comments.ContentId AND (M2.MovieType IN ('BL', 'GL') OR M2.isBl = 1))
                      OR EXISTS (SELECT 1 FROM Episode E2 JOIN Series S2 ON S2.ID = E2.SeriesId WHERE E2.ID = Comments.ContentId AND (S2.SeriesType IN ('BL', 'GL') OR S2.isBl = 1 OR EXISTS (SELECT 1 FROM SeriesCategories SC WHERE SC.SeriesID = S2.ID AND SC.CategoryID IN (52, 63))))
                      OR EXISTS (SELECT 1 FROM Series S2 WHERE S2.ID = Comments.ContentId AND (S2.SeriesType IN ('BL', 'GL') OR S2.isBl = 1 OR EXISTS (SELECT 1 FROM SeriesCategories SC WHERE SC.SeriesID = S2.ID AND SC.CategoryID IN (52, 63))))
                      OR EXISTS (SELECT 1 FROM Upcoming U2 WHERE U2.ID = Comments.ContentId AND U2.isBl = 1)
                  )
                """.formatted(BATCH_SIZE), batchToken);

        if (claimed <= 0) {
            return 0;
        }

        List<ModerationCandidate> candidates = fetchClaimedCandidates(batchToken);
        if (candidates.isEmpty()) {
            return 0;
        }

        Map<String, AiDecision> decisions;
        try {
            decisions = classifyBatchWithGemini(candidates);
        } catch (Exception e) {
            logger.warn("Gemini moderation batch failed (fail-safe -> PENDING_REVIEW): {}", e.getMessage());
            markBatchFailSafe(candidates, "AI servisine ulaşılamadı veya zaman aşımı, manuel onay bekliyor.");
            return candidates.size();
        }

        for (ModerationCandidate c : candidates) {
            AiDecision decision = decisions.get(c.id().toString());
            if (decision == null) {
                applyHold(c.id(), "FAIL_SAFE", "AI yanıtında kayıt bulunamadı, manuel onay bekliyor.", null);
                continue;
            }

            String category = normalizeCategory(decision.category());
            double confidence = clampConfidence(decision.confidence());
            double threshold = c.approvedCount() >= TRUSTED_USER_MIN_APPROVED
                    ? TRUSTED_USER_CONFIDENCE_THRESHOLD
                    : STANDARD_CONFIDENCE_THRESHOLD;
            String note = trimNote(decision.reason());

            if ("APPROVE".equalsIgnoreCase(decision.action())
                    && "NORMAL".equals(category)
                    && confidence >= threshold) {
                jdbcTemplate.update("""
                        UPDATE Comments
                        SET IsApproved = 1,
                            ModerationStatus = 'AUTO_APPROVED',
                            ModerationReason = 'NORMAL',
                            AiNote = ?,
                            ModerationConfidence = ?,
                            ModeratedAt = GETUTCDATE()
                        WHERE ID = ?
                        """, note, confidence, c.id().toString());
                onCommentApproved(c);
            } else {
                String finalReason = ("APPROVE".equalsIgnoreCase(decision.action()) && "NORMAL".equals(category))
                        ? "LOW_CONFIDENCE"
                        : category;
                String finalNote = note;
                if ("LOW_CONFIDENCE".equals(finalReason) && (finalNote == null || finalNote.isBlank())) {
                    finalNote = "Güven puanı eşik değerin altında kaldığı için onaya alındı.";
                }
                applyHold(c.id(), finalReason, finalNote, confidence);
            }
        }

        return candidates.size();
    }

    private void recoverStaleProcessingRows() {
        try {
            jdbcTemplate.update("""
                    UPDATE Comments
                    SET ModerationStatus = 'PENDING_AI',
                        ModerationReason = 'ANALYZING'
                    WHERE ModerationStatus LIKE 'PROC[_]%'
                      AND IsApproved = 0
                      AND ModeratedAt < DATEADD(MINUTE, -2, GETUTCDATE())
                    """);
        } catch (Exception ignored) {}
    }

    private List<ModerationCandidate> fetchClaimedCandidates(String batchToken) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT c.ID, c.UserId, c.ContentId, COALESCE(p.Nickname, c.Nickname) AS Nickname,
                       c.Text, c.Spoiler, c.ParentId,
                       (SELECT COUNT(*) FROM Comments c2 WHERE c2.UserId = c.UserId AND c2.IsApproved = 1) AS ApprovedCount
                FROM Comments c
                LEFT JOIN Person p ON c.UserId = p.ID
                WHERE c.ModerationStatus = ?
                ORDER BY c.CreatedAt ASC
                """, batchToken);

        List<ModerationCandidate> list = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            try {
                UUID id = UUID.fromString(r.get("ID").toString());
                UUID userId = r.get("UserId") != null ? UUID.fromString(r.get("UserId").toString()) : null;
                UUID contentId = r.get("ContentId") != null ? UUID.fromString(r.get("ContentId").toString()) : null;
                String nickname = r.get("Nickname") != null ? r.get("Nickname").toString() : "Kullanıcı";
                String text = r.get("Text") != null ? r.get("Text").toString() : "";
                boolean spoiler = Boolean.TRUE.equals(r.get("Spoiler"))
                        || (r.get("Spoiler") instanceof Number n && n.intValue() == 1);
                UUID parentId = r.get("ParentId") != null ? UUID.fromString(r.get("ParentId").toString()) : null;
                int approvedCount = r.get("ApprovedCount") instanceof Number n ? n.intValue() : 0;
                list.add(new ModerationCandidate(id, userId, contentId, nickname, text, spoiler, parentId, approvedCount));
            } catch (Exception ignored) {}
        }
        return list;
    }

    protected Map<String, AiDecision> classifyBatchWithGemini(List<ModerationCandidate> candidates) throws Exception {
        String effectiveKey = (apiKey != null && !apiKey.trim().isEmpty()) ? apiKey.trim() : System.getenv("GEMINI_API_KEY");
        if (effectiveKey == null || effectiveKey.isBlank() || effectiveKey.contains("BURAYA_GEMINI")) {
            throw new IllegalStateException("Gemini API key missing");
        }

        String effectiveModel = (model != null && !model.trim().isEmpty()) ? model.trim() : "gemini-3.5-flash-lite";
        String envModel = System.getenv("GEMINI_API_MODEL");
        if (envModel != null && !envModel.trim().isEmpty()) {
            effectiveModel = envModel.trim();
        }

        List<Map<String, Object>> inputList = new ArrayList<>();
        for (ModerationCandidate c : candidates) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("id", c.id().toString());
            entry.put("nickname", c.nickname());
            entry.put("spoilerTagged", c.spoiler());
            entry.put("isReply", c.parentId() != null);
            entry.put("approvedHistoryCount", c.approvedCount());
            entry.put("text", c.text().length() > 1000 ? c.text().substring(0, 1000) : c.text());
            inputList.add(entry);
        }

        String systemPrompt = """
                Sen bir Türkçe dizi/film platformunun yorum moderatörüsün.
                Sana JSON dizisi olarak kullanıcı yorumları verilecek. Her yorumu anlamsal olarak analiz et ve şu kategorilerden birine ayır:
                1. NORMAL: Doğal izleyici tepkileri, duygular, oyunculuk/sahne yorumları, sohbet, kendi kendine tahmin ("Sonunda 2. filmi geliyor", "Aşırı iyi sahneydi"). -> action = "APPROVE"
                2. ADMIN_INQUIRY: Doğrudan yöneticiye, çevirmene veya teknik ekibe yöneltilen sorular/talepler ("Devamı gelecek mi admin?", "Yeni bölüm ne zaman yüklenir?", "Çeviri bitti mi?", "Video açılmıyor", "Ses kaymış", "Link bozuk"). -> action = "HOLD"
                3. PROFANITY_OR_TOXIC: Örtülü veya açık küfür, hakaret, nefret söylemi, diğer üyelere sataşma/zorbalık. -> action = "HOLD"
                4. SPAM_OR_AD: Reklam, başka site/kanal yönlendirmesi, anlamsız rastgele harfler/spam. -> action = "HOLD"
                5. UNMARKED_SPOILER: "spoilerTagged": false olmasına rağmen dizinin/filmin kritik olay örgüsünü, finalini, katil/ölüm/ihanet gibi büyük sürprizlerini açıkça ele veren yorumlar. ("spoilerTagged": true ise UNMARKED_SPOILER sayma.) -> action = "HOLD"

                ZORUNLU KURALLAR:
                - Sadece aşağıdaki formatta geçerli bir JSON dizisi döndür.
                - "confidence" değeri 0.0 ile 1.0 arasında gerçekçi bir sayı olmalıdır. Emin olmadığın durumlarda düşük güven ver (0.60 - 0.80) veya HOLD seç.
                - "reason" alanı adminin tek bakışta anlayabileceği en fazla 120 karakterlik net Türkçe açıklama olsun.
                JSON formatı:
                [
                  {
                    "id": "yorum_id",
                    "action": "APPROVE",
                    "category": "NORMAL",
                    "confidence": 0.96,
                    "reason": "Kullanıcı dizi hakkındaki olumlu tepkisini paylaşıyor."
                  }
                ]
                """;

        String userContent = "İncelenecek yorum listesi:\n" + objectMapper.writeValueAsString(inputList);

        Map<String, Object> generationConfig = new HashMap<>();
        generationConfig.put("temperature", 0.1);
        generationConfig.put("response_mime_type", "application/json");

        List<Map<String, String>> safetySettings = List.of(
                Map.of("category", "HARM_CATEGORY_HARASSMENT", "threshold", "BLOCK_NONE"),
                Map.of("category", "HARM_CATEGORY_HATE_SPEECH", "threshold", "BLOCK_NONE"),
                Map.of("category", "HARM_CATEGORY_SEXUALLY_EXPLICIT", "threshold", "BLOCK_NONE"),
                Map.of("category", "HARM_CATEGORY_DANGEROUS_CONTENT", "threshold", "BLOCK_NONE")
        );

        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("system_instruction", Map.of("parts", List.of(Map.of("text", systemPrompt))));
        requestBody.put("contents", List.of(Map.of("parts", List.of(Map.of("text", userContent)))));
        requestBody.put("generationConfig", generationConfig);
        requestBody.put("safetySettings", safetySettings);

        String url = "https://generativelanguage.googleapis.com/v1beta/models/" + effectiveModel + ":generateContent?key=" + effectiveKey;
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(requestBody, headers);

        String responseStr = postWithRetry(url, entity);
        if (responseStr == null || responseStr.isBlank()) {
            throw new IllegalStateException("Empty Gemini response");
        }

        JsonNode rootNode = objectMapper.readTree(responseStr);
        JsonNode partsNode = rootNode.path("candidates").path(0).path("content").path("parts");
        if (!partsNode.isArray() || partsNode.isEmpty()) {
            throw new IllegalStateException("Missing candidates parts");
        }

        String jsonText = extractJsonArray(partsNode.get(0).path("text").asText(""));
        List<Map<String, Object>> rawResults = objectMapper.readValue(jsonText, new TypeReference<>() {});

        Map<String, AiDecision> map = new HashMap<>();
        for (Map<String, Object> raw : rawResults) {
            String id = raw.get("id") != null ? raw.get("id").toString() : null;
            if (id == null || id.isBlank()) continue;
            String action = raw.get("action") != null ? raw.get("action").toString() : "HOLD";
            String category = raw.get("category") != null ? raw.get("category").toString() : "FAIL_SAFE";
            double conf = 0.0;
            Object confObj = raw.get("confidence");
            if (confObj instanceof Number n) {
                conf = n.doubleValue();
            } else if (confObj != null) {
                try { conf = Double.parseDouble(confObj.toString()); } catch (Exception ignored) {}
            }
            String reason = raw.get("reason") != null ? raw.get("reason").toString() : "";
            map.put(id, new AiDecision(id, action, category, conf, reason));
        }
        return map;
    }

    private String postWithRetry(String url, HttpEntity<Map<String, Object>> entity) throws Exception {
        Exception lastException = null;
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                String res = restTemplate.postForObject(url, entity, String.class);
                if (res != null && !res.isBlank()) {
                    return res;
                }
                lastException = new IllegalStateException("Empty Gemini response");
            } catch (Exception ex) {
                lastException = ex;
            }
            if (attempt < 2) {
                try {
                    Thread.sleep(250);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw lastException;
                }
            }
        }
        throw lastException;
    }

    private String extractJsonArray(String text) {
        String cleaned = text == null ? "" : text.trim();
        if (cleaned.startsWith("```")) {
            Matcher m = Pattern.compile("```(?:json)?\\s*([\\s\\S]*?)```", Pattern.CASE_INSENSITIVE).matcher(cleaned);
            if (m.find()) {
                cleaned = m.group(1).trim();
            }
        }
        int start = cleaned.indexOf('[');
        int end = cleaned.lastIndexOf(']');
        if (start >= 0 && end > start) {
            return cleaned.substring(start, end + 1);
        }
        int objStart = cleaned.indexOf('{');
        int objEnd = cleaned.lastIndexOf('}');
        if (objStart >= 0 && objEnd > objStart) {
            return "[" + cleaned.substring(objStart, objEnd + 1) + "]";
        }
        return cleaned;
    }

    private void markBatchFailSafe(List<ModerationCandidate> candidates, String note) {
        for (ModerationCandidate c : candidates) {
            applyHold(c.id(), "FAIL_SAFE", note, null);
        }
    }

    private void applyHold(UUID commentId, String reason, String aiNote, Double confidence) {
        jdbcTemplate.update("""
                UPDATE Comments
                SET IsApproved = 0,
                    ModerationStatus = 'PENDING_REVIEW',
                    ModerationReason = ?,
                    AiNote = ?,
                    ModerationConfidence = ?,
                    ModeratedAt = GETUTCDATE()
                WHERE ID = ?
                """, reason, trimNote(aiNote), confidence, commentId.toString());
    }

    public int processPendingBldReplyNotifications() {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT TOP 20 c.ID, c.UserId, c.ContentId, COALESCE(p.Nickname, c.Nickname) AS Nickname,
                       c.Text, c.Spoiler, c.ParentId
                FROM Comments c
                LEFT JOIN Person p ON c.UserId = p.ID
                WHERE c.BldNotifyPending = 1 AND c.IsApproved = 1 AND c.ParentId IS NOT NULL
                """);
        int dispatched = 0;
        for (Map<String, Object> r : rows) {
            UUID id = parseUuid(r.get("ID"));
            if (id == null) continue;
            int claimed = jdbcTemplate.update(
                    "UPDATE Comments SET BldNotifyPending = 0 WHERE ID = ? AND BldNotifyPending = 1",
                    id.toString());
            if (claimed <= 0) continue;
            ModerationCandidate candidate = new ModerationCandidate(
                    id,
                    parseUuid(r.get("UserId")),
                    parseUuid(r.get("ContentId")),
                    r.get("Nickname") != null ? r.get("Nickname").toString() : "Kullanıcı",
                    r.get("Text") != null ? r.get("Text").toString() : "",
                    Boolean.TRUE.equals(r.get("Spoiler")),
                    parseUuid(r.get("ParentId")),
                    0
            );
            dispatchDeferredReplyNotification(candidate, false);
            dispatched++;
        }
        return dispatched;
    }

    private void onCommentApproved(ModerationCandidate candidate) {
        try {
            if (candidate.parentId() != null) {
                dispatchDeferredReplyNotification(candidate, true);
            }
        } catch (Exception ignored) {}

        try {
            if (candidate.userId() != null && badgeService != null) {
                badgeService.evaluateUserBadges(candidate.userId());
            }
        } catch (Exception ignored) {}
    }

    private void dispatchDeferredReplyNotification(ModerationCandidate candidate, boolean createDbNotification) {
        try {
            Map<String, Object> row = jdbcTemplate.queryForMap("""
                    SELECT c.UserId AS ParentAuthorId,
                           p_parent.Nickname AS ParentAuthorNickname,
                           COALESCE(m.Name,
                               (CASE WHEN e.ID IS NOT NULL THEN (SELECT TOP 1 s2.Name FROM Series s2 WHERE s2.ID = e.SeriesId) + ' ' + CAST(e.SeasonNumber AS VARCHAR) + '. Sezon ' + CAST(e.EpisodeNumber AS VARCHAR) + '. Bölüm' ELSE NULL END),
                               s.Name, u.Name, 'İçerik') AS ContentName,
                           COALESCE(e.Slug, m.Slug, s.Slug, u.Slug, CAST(? AS VARCHAR(36))) AS ContentSlug
                    FROM Comments c
                    JOIN Person p_parent ON c.UserId = p_parent.ID
                    LEFT JOIN Movie m ON ? = m.ID
                    LEFT JOIN Series s ON ? = s.ID
                    LEFT JOIN Episode e ON ? = e.ID
                    LEFT JOIN Upcoming u ON ? = u.ID
                    WHERE c.ID = ?
                      AND (
                          EXISTS (SELECT 1 FROM MovieCategories MC WHERE MC.MovieID = ? AND MC.CategoryID IN (52, 63))
                          OR EXISTS (SELECT 1 FROM Movie M2 WHERE M2.ID = ? AND (M2.MovieType IN ('BL', 'GL') OR M2.isBl = 1))
                          OR EXISTS (SELECT 1 FROM Episode E2 JOIN Series S2 ON S2.ID = E2.SeriesId WHERE E2.ID = ? AND (S2.SeriesType IN ('BL', 'GL') OR S2.isBl = 1 OR EXISTS (SELECT 1 FROM SeriesCategories SC WHERE SC.SeriesID = S2.ID AND SC.CategoryID IN (52, 63))))
                          OR EXISTS (SELECT 1 FROM Series S2 WHERE S2.ID = ? AND (S2.SeriesType IN ('BL', 'GL') OR S2.isBl = 1 OR EXISTS (SELECT 1 FROM SeriesCategories SC WHERE SC.SeriesID = S2.ID AND SC.CategoryID IN (52, 63))))
                          OR EXISTS (SELECT 1 FROM Upcoming U2 WHERE U2.ID = ? AND U2.isBl = 1)
                      )
                    """,
                    candidate.contentId() != null ? candidate.contentId().toString() : "",
                    candidate.contentId() != null ? candidate.contentId().toString() : null,
                    candidate.contentId() != null ? candidate.contentId().toString() : null,
                    candidate.contentId() != null ? candidate.contentId().toString() : null,
                    candidate.contentId() != null ? candidate.contentId().toString() : null,
                    candidate.parentId().toString(),
                    candidate.contentId() != null ? candidate.contentId().toString() : null,
                    candidate.contentId() != null ? candidate.contentId().toString() : null,
                    candidate.contentId() != null ? candidate.contentId().toString() : null,
                    candidate.contentId() != null ? candidate.contentId().toString() : null,
                    candidate.contentId() != null ? candidate.contentId().toString() : null);

            UUID parentAuthorId = row.get("ParentAuthorId") != null ? UUID.fromString(row.get("ParentAuthorId").toString()) : null;
            if (parentAuthorId == null || parentAuthorId.equals(candidate.userId())) return;

            String parentNickname = (String) row.get("ParentAuthorNickname");
            if (parentNickname == null || parentNickname.isBlank()) return;

            String contentName = (String) row.get("ContentName");
            String contentSlug = (String) row.get("ContentSlug");
            String title = (candidate.nickname() != null ? candidate.nickname() : "Biri") + " yorumunuza yanıt verdi";
            String cleanText = candidate.text() != null ? candidate.text().trim() : "";
            String snippet = cleanText.length() > 80 ? cleanText.substring(0, 77) + "..." : cleanText;
            String message = snippet;

            if (createDbNotification && notificationService != null) {
                notificationService.createNotification(title, message, candidate.contentId(), "CommentReply", parentAuthorId, contentSlug);
            }
            if (messagingTemplate != null) {
                Map<String, Object> wsPayload = new HashMap<>();
                wsPayload.put("type", "COMMENT_REPLY");
                if (candidate.id() != null) {
                    wsPayload.put("commentId", candidate.id().toString());
                }
                wsPayload.put("title", title);
                wsPayload.put("message", message);
                wsPayload.put("replierNickname", candidate.nickname());
                wsPayload.put("contentName", contentName);
                wsPayload.put("contentSlug", contentSlug);
                wsPayload.put("text", snippet);
                wsPayload.put("url", "/" + contentSlug + "#comments");
                messagingTemplate.convertAndSend("/topic/notifications/" + parentNickname, wsPayload);
            }
            if (webPushService != null) {
                String pushTag = "reply_" + (candidate.id() != null ? candidate.id() : System.currentTimeMillis());
                webPushService.sendPushAsync(parentNickname, title, message,
                        "/" + contentSlug + "#comments", pushTag);
            }
        } catch (Exception ex) {
            logger.warn("Deferred reply notification dispatch failed for reply {}: {}", candidate.id(), ex.getMessage());
        }
    }

    private UUID parseUuid(Object raw) {
        if (raw == null) return null;
        if (raw instanceof UUID u) return u;
        try {
            return UUID.fromString(raw.toString());
        } catch (Exception e) {
            return null;
        }
    }

    private String normalizeCategory(String rawCategory) {
        if (rawCategory == null) return "FAIL_SAFE";
        String up = rawCategory.trim().toUpperCase(Locale.ROOT);
        return ALLOWED_CATEGORIES.contains(up) ? up : "FAIL_SAFE";
    }

    private double clampConfidence(double confidence) {
        if (Double.isNaN(confidence) || Double.isInfinite(confidence)) return 0.0;
        return Math.max(0.0, Math.min(1.0, confidence));
    }

    private String trimNote(String note) {
        if (note == null) return null;
        String clean = note.trim();
        return clean.length() > 480 ? clean.substring(0, 480) : clean;
    }
}
