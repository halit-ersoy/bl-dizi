package com.ses.bldizi.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ses.bldizi.model.Person;
import com.ses.bldizi.repository.PersonRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * Asynchronous, fail-safe WhatsApp alert dispatcher for BLDizi with Gemini AI summarization.
 * Never sends raw verbatim user comments/reports; summarizes intent and request cleanly in Turkish.
 */
@Service
public class WhatsAppAlertService {

    private static final Logger log = LoggerFactory.getLogger(WhatsAppAlertService.class);
    private static final Set<String> STAFF_ROLES = Set.of("ADMIN", "SUPER_ADMIN", "KURUCU", "GELISTIRICI", "CEVIRMEN");
    private static final Pattern ADMIN_HINT_PATTERN = Pattern.compile(
            "(?iu)(admin|yetkili|kurucu|geli[sş]tirici|gelistirici|[cç]evirmen|cevirmen|moderat[oö]r|yard[iı]m|" +
                    "ne zaman|a[cç][iı]lm[iı]yor|[cç]al[iı][sş]m[iı]yor|bozuk|altyaz[iı]|dublaj|ekler misin|ekleyin|" +
                    "y[uü]kler misin|d[uü]zelt|sorun|hata|\\?)"
    );
    private static final long ALERT_CONFIG_CACHE_MS = 60_000L;
    private static final String DEFAULT_COMMENT_TEMPLATE = "[{site}] Yeni yorum ({gonderen})\n{icerik}: {ozet}";
    private static final String DEFAULT_REPORT_TEMPLATE = "[{site}] Kullanıcı bildirimi\n{bildiren} → {bildirilen}: {ozet}";
    private static final DateTimeFormatter TR_TIME_FMT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private final String sourceTag = "BLDIZI";
    private final String siteLabel = "BLDizi";
    private final String serviceUrl;
    private final String apiKey;
    private final String defaultAlertGroup;
    private final String geminiApiKey;
    private final String geminiModel;
    private final PersonRepository personRepository;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final ExecutorService executor;

    private volatile String cachedGroupAlias;
    private volatile boolean cachedEnabled = true;
    private volatile String cachedCommentTemplate = DEFAULT_COMMENT_TEMPLATE;
    private volatile String cachedReportTemplate = DEFAULT_REPORT_TEMPLATE;
    private volatile long lastConfigFetchMs = 0L;

    @Autowired
    public WhatsAppAlertService(
            @Value("${whatsapp.service.url:${WHATSAPP_SERVICE_URL:http://127.0.0.1:8050}}") String serviceUrl,
            @Value("${whatsapp.service.api-key:${WHATSAPP_API_KEY:${WHATSAPP_ADMIN_API_KEY:}}}") String apiKey,
            @Value("${whatsapp.alert.group:${WHATSAPP_ALERT_GROUP:ekip}}") String defaultAlertGroup,
            @Value("${gemini.api.key:${GEMINI_API_KEY:}}") String geminiApiKey,
            @Value("${gemini.api.model:${GEMINI_MODEL:gemini-3.5-flash-lite}}") String geminiModel,
            PersonRepository personRepository,
            JdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper
    ) {
        this.serviceUrl = serviceUrl == null ? "http://127.0.0.1:8050" : serviceUrl.replaceAll("/+$", "");
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.defaultAlertGroup = (defaultAlertGroup == null || defaultAlertGroup.isBlank()) ? "ekip" : defaultAlertGroup.trim();
        this.cachedGroupAlias = this.defaultAlertGroup;
        this.geminiApiKey = geminiApiKey == null ? "" : geminiApiKey.trim();
        this.geminiModel = (geminiModel == null || geminiModel.isBlank()) ? "gemini-3.5-flash-lite" : geminiModel.trim();
        this.personRepository = personRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(3))
                .build();
        this.executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "bldizi-wa-alert");
            t.setDaemon(true);
            return t;
        });
    }

    public void notifyCommentIfAdminDirectedAsync(UUID authorId, String contentId, UUID parentId, String rawText) {
        if (apiKey.isEmpty() || rawText == null || rawText.isBlank()) {
            return;
        }
        executor.submit(() -> {
            try {
                handleCommentAlert(authorId, contentId, parentId, rawText);
            } catch (Exception ex) {
                log.warn("BLDizi WhatsApp comment alert failed: {}", ex.getClass().getSimpleName());
            }
        });
    }

    public void notifyUserReportAsync(UUID reporterId, String reportedNickname, String reason, String rawContext) {
        if (apiKey.isEmpty() || reportedNickname == null || reportedNickname.isBlank()) {
            return;
        }
        executor.submit(() -> {
            try {
                handleUserReportAlert(reporterId, reportedNickname, reason, rawContext);
            } catch (Exception ex) {
                log.warn("BLDizi WhatsApp user report alert failed: {}", ex.getClass().getSimpleName());
            }
        });
    }

    void handleCommentAlert(UUID authorId, String contentId, UUID parentId, String rawText) {
        AlertTarget target = getAlertTarget();
        if (!target.enabled()) return;

        String authorNickname = "Bilinmeyen";
        if (authorId != null && personRepository != null) {
            Optional<Person> authorOpt = personRepository.findById(authorId);
            if (authorOpt.isPresent()) {
                Person author = authorOpt.get();
                String role = author.getRole() == null ? "" : author.getRole().toUpperCase(Locale.ROOT);
                if (STAFF_ROLES.contains(role)) {
                    return;
                }
                if (author.getNickname() != null && !author.getNickname().isBlank()) {
                    authorNickname = author.getNickname().trim();
                }
            }
        }

        boolean replyToStaff = isParentAuthorStaff(parentId);
        boolean hasHint = ADMIN_HINT_PATTERN.matcher(rawText).find();
        if (!replyToStaff && !hasHint) {
            return;
        }

        String contentName = resolveContentName(contentId);
        AiSummary summary = summarizeCommentWithAi(authorNickname, contentName, replyToStaff, rawText);
        if (!summary.shouldNotify()) {
            return;
        }

        String msg = renderTemplate(target.commentTemplate(), Map.of(
                "site", siteLabel,
                "gonderen", authorNickname,
                "icerik", contentName,
                "konu", summary.intent(),
                "ozet", summary.summary(),
                "tarih", nowTr()
        ));
        dispatchGroupMessage(msg, target.groupAlias());
    }

    void handleUserReportAlert(UUID reporterId, String reportedNickname, String reason, String rawContext) {
        AlertTarget target = getAlertTarget();
        if (!target.enabled()) return;

        String reporterNickname = "Bilinmeyen";
        if (reporterId != null && personRepository != null) {
            Optional<Person> reporterOpt = personRepository.findById(reporterId);
            if (reporterOpt.isPresent() && reporterOpt.get().getNickname() != null && !reporterOpt.get().getNickname().isBlank()) {
                reporterNickname = reporterOpt.get().getNickname().trim();
            }
        }

        String fullReason = (reason == null || reason.isBlank()) ? "Belirtilmedi" : reason.trim();
        String categoryOnly = extractReasonCategory(fullReason);
        String combinedContext = (rawContext == null || rawContext.isBlank()) ? fullReason : (fullReason + " - " + rawContext);
        AiSummary summary = summarizeReportWithAi(reporterNickname, reportedNickname, categoryOnly, combinedContext);

        String msg = renderTemplate(target.reportTemplate(), Map.of(
                "site", siteLabel,
                "bildiren", reporterNickname,
                "bildirilen", reportedNickname.trim(),
                "neden", categoryOnly,
                "konu", summary.intent(),
                "ozet", summary.summary(),
                "tarih", nowTr()
        ));
        dispatchGroupMessage(msg, target.groupAlias());
    }

    private boolean isParentAuthorStaff(UUID parentId) {
        if (parentId == null || jdbcTemplate == null) return false;
        try {
            List<String> roles = jdbcTemplate.query(
                    "SELECT p.Role FROM Comments c JOIN Person p ON c.UserId = p.ID WHERE c.ID = ?",
                    (rs, i) -> rs.getString(1),
                    parentId.toString()
            );
            if (roles.isEmpty() || roles.get(0) == null) return false;
            return STAFF_ROLES.contains(roles.get(0).trim().toUpperCase(Locale.ROOT));
        } catch (Exception ignored) {
            return false;
        }
    }

    private String resolveContentName(String contentId) {
        if (contentId == null || contentId.isBlank() || jdbcTemplate == null) return "İçerik";
        try {
            String sql = """
                    SELECT TOP 1 COALESCE(
                        m.Name,
                        (CASE WHEN e.ID IS NOT NULL THEN
                            COALESCE((SELECT TOP 1 s2.Name FROM Series s2 WHERE s2.ID = e.SeriesId) + ' ', '')
                            + CAST(e.SeasonNumber AS VARCHAR) + '. Sezon ' + CAST(e.EpisodeNumber AS VARCHAR) + '. Bölüm'
                        ELSE NULL END),
                        s.Name,
                        u.Name,
                        'İçerik'
                    ) AS ContentName
                    FROM (SELECT TRY_CAST(? AS UNIQUEIDENTIFIER) AS CID) x
                    LEFT JOIN Movie m ON m.ID = x.CID
                    LEFT JOIN Episode e ON e.ID = x.CID
                    LEFT JOIN Series s ON s.ID = x.CID
                    LEFT JOIN Upcoming u ON u.ID = x.CID
                    """;
            String name = jdbcTemplate.queryForObject(sql, String.class, contentId.trim());
            return (name == null || name.isBlank()) ? "İçerik" : name.trim();
        } catch (Exception ignored) {
            return "İçerik";
        }
    }

    AiSummary summarizeCommentWithAi(String author, String contentName, boolean replyToStaff, String rawText) {
        String systemPrompt = """
                Sen bir BL dizi/film sitesi için Türkçe bildirim özetleyicisisin.
                Sana gelen bir kullanıcı yorumunun yönetici/admin/çevirmen ekibine yönelik bir soru, teknik sorun veya talep olup olmadığını belirle.
                ASLA yorumun ham metnini birebir kopyalama veya uzun alıntı yapma.
                Kişisel veri, e-posta, şifre, telefon numarası veya bağlantı varsa kesinlikle çıktıya yazma.
                Yalnızca şu JSON formatında yanıt ver:
                {"notify": true/false, "intent": "2-3 kelimelik talep türü", "summary": "Tek kısa cümleyle ne istendiği (en fazla 15 kelime)"}
                Eğer yorum yalnızca normal bir izleyici yorumuysa (soru/talep/arıza yoksa) ve ekibe yanıt değilse "notify": false döndür.
                """;
        String userText = String.format(
                "Ekip yorumuna yanıt mı: %s\nİçerik: %s\nKullanıcı: %s\nYorum metni: %s",
                replyToStaff ? "EVET" : "HAYIR",
                contentName,
                author,
                truncate(rawText, 900)
        );
        AiSummary ai = callGeminiJson(systemPrompt, userText);
        if (ai != null) {
            if (replyToStaff && !ai.shouldNotify()) {
                return new AiSummary(true, ai.intent(), ai.summary());
            }
            return ai;
        }
        if (replyToStaff) {
            return new AiSummary(
                    true,
                    "Ekibe Yanıt / Yorum",
                    "Kullanıcı bir ekip yorumuna yanıt bıraktı. Ayrıntılar için admin panelindeki yorumlar bölümünü kontrol edin."
            );
        }
        return new AiSummary(false, "", "");
    }

    AiSummary summarizeReportWithAi(String reporter, String reported, String reason, String rawContext) {
        String systemPrompt = """
                Sen bir BL dizi/film sitesi için Türkçe moderasyon bildirim özetleyicisisin.
                Bir kullanıcının başka bir kullanıcıyı bildirme (şikayet) kaydını yöneticiler için kısaca özetle.
                ASLA ham şikayet metnini veya küfür/hakaret/özel mesaj içeriğini birebir kopyalama.
                Kişisel veri, e-posta, şifre veya bağlantı ekleme.
                Yalnızca şu JSON formatında yanıt ver:
                {"notify": true, "intent": "2-3 kelimelik kategori", "summary": "Tek kısa ve sade cümlelik özet (en fazla 15 kelime, resmi tavsiye cümlesi ekleme)"}
                """;
        String userText = String.format(
                "Bildiren: %s\nBildirilen: %s\nBildirim nedeni: %s\nAçıklama/bağlam: %s",
                reporter,
                reported,
                reason,
                truncate(rawContext == null ? "" : rawContext, 900)
        );
        AiSummary ai = callGeminiJson(systemPrompt, userText);
        if (ai != null) {
            return new AiSummary(true, ai.intent(), ai.summary());
        }
        return new AiSummary(
                true,
                "Kullanıcı Şikayeti",
                "Bir kullanıcı moderasyon incelemesi gerektiren bir bildirim oluşturdu. Ayrıntılar için admin panelini kontrol edin."
        );
    }

    protected AiSummary callGeminiJson(String systemPrompt, String userContent) {
        if (geminiApiKey.isEmpty() || geminiApiKey.contains("BURAYA_GEMINI")) {
            return null;
        }
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("system_instruction", Map.of("parts", List.of(Map.of("text", systemPrompt))));
            body.put("contents", List.of(Map.of("parts", List.of(Map.of("text", userContent)))));
            body.put("generationConfig", Map.of(
                    "temperature", 0.2,
                    "response_mime_type", "application/json"
            ));
            body.put("safetySettings", List.of(
                    Map.of("category", "HARM_CATEGORY_HARASSMENT", "threshold", "BLOCK_NONE"),
                    Map.of("category", "HARM_CATEGORY_HATE_SPEECH", "threshold", "BLOCK_NONE"),
                    Map.of("category", "HARM_CATEGORY_SEXUALLY_EXPLICIT", "threshold", "BLOCK_NONE"),
                    Map.of("category", "HARM_CATEGORY_DANGEROUS_CONTENT", "threshold", "BLOCK_NONE")
            ));

            String url = "https://generativelanguage.googleapis.com/v1beta/models/" + geminiModel + ":generateContent?key=" + geminiApiKey;
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body), StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                log.warn("BLDizi Gemini summary HTTP {}", resp.statusCode());
                return null;
            }
            JsonNode root = objectMapper.readTree(resp.body());
            String text = root.path("candidates").path(0).path("content").path("parts").path(0).path("text").asText("");
            if (text.isBlank()) return null;
            String cleanJson = extractJsonObject(text);
            JsonNode parsed = objectMapper.readTree(cleanJson);
            boolean notify = parsed.path("notify").asBoolean(false);
            String intent = parsed.path("intent").asText("Genel Bildirim").trim();
            String summary = parsed.path("summary").asText("").trim();
            if (summary.isBlank()) return null;
            return new AiSummary(notify, truncate(intent, 80), truncate(summary, 500));
        } catch (Exception ex) {
            log.warn("BLDizi Gemini summary error: {}", ex.getClass().getSimpleName());
            return null;
        }
    }

    private AlertTarget getAlertTarget() {
        long now = System.currentTimeMillis();
        if ((now - lastConfigFetchMs) < ALERT_CONFIG_CACHE_MS) {
            return new AlertTarget(cachedEnabled, cachedGroupAlias, cachedCommentTemplate, cachedReportTemplate);
        }
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(serviceUrl + "/api/v1/settings/alerts"))
                    .timeout(Duration.ofSeconds(3))
                    .header("X-API-Key", apiKey)
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                JsonNode node = objectMapper.readTree(resp.body());
                String alias = node.path("alert_group_alias").asText("").trim();
                boolean enabled = node.path("auto_notify_enabled").asBoolean(true);
                String cTpl = node.path("comment_template").asText("").trim();
                String rTpl = node.path("report_template").asText("").trim();
                cachedGroupAlias = alias.isEmpty() ? defaultAlertGroup : alias;
                cachedEnabled = enabled;
                cachedCommentTemplate = cTpl.isEmpty() ? DEFAULT_COMMENT_TEMPLATE : cTpl;
                cachedReportTemplate = rTpl.isEmpty() ? DEFAULT_REPORT_TEMPLATE : rTpl;
                lastConfigFetchMs = now;
            }
        } catch (Exception ex) {
            lastConfigFetchMs = now - ALERT_CONFIG_CACHE_MS + 10_000L;
        }
        return new AlertTarget(cachedEnabled, cachedGroupAlias, cachedCommentTemplate, cachedReportTemplate);
    }

    protected void dispatchGroupMessage(String message, String groupAlias) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("source", sourceTag);
            payload.put("group", groupAlias);
            payload.put("message", message);

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(serviceUrl + "/api/v1/send-group"))
                    .timeout(Duration.ofSeconds(5))
                    .header("X-API-Key", apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload), StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                log.warn("BLDizi WhatsApp send-group HTTP {} (group={})", resp.statusCode(), groupAlias);
            }
        } catch (Exception ex) {
            log.warn("BLDizi WhatsApp send-group unreachable: {}", ex.getClass().getSimpleName());
        }
    }

    static String renderTemplate(String template, Map<String, String> values) {
        String result = template == null ? "" : template;
        for (Map.Entry<String, String> e : values.entrySet()) {
            result = result.replace("{" + e.getKey() + "}", e.getValue() == null ? "" : e.getValue());
        }
        return result.trim();
    }

    static String extractReasonCategory(String reason) {
        if (reason == null || reason.isBlank()) return "Belirtilmedi";
        int colon = reason.indexOf(':');
        if (colon > 0) {
            return reason.substring(0, colon).trim();
        }
        return reason.trim();
    }

    private static String nowTr() {
        return ZonedDateTime.now(ZoneId.of("Europe/Istanbul")).format(TR_TIME_FMT);
    }

    private static String extractJsonObject(String text) {
        String trimmed = text.trim();
        int start = trimmed.indexOf('{');
        int end = trimmed.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return trimmed.substring(start, end + 1);
        }
        return trimmed;
    }

    private static String truncate(String text, int max) {
        if (text == null) return "";
        String t = text.trim();
        return t.length() <= max ? t : t.substring(0, max - 3) + "...";
    }

    public record AiSummary(boolean shouldNotify, String intent, String summary) {}
    private record AlertTarget(boolean enabled, String groupAlias, String commentTemplate, String reportTemplate) {}
}
