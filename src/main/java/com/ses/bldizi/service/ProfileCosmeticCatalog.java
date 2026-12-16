package com.ses.bldizi.service;

import com.ses.bldizi.model.BadgeDefinition;

import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public final class ProfileCosmeticCatalog {

    private ProfileCosmeticCatalog() {
    }

    public static final int UNLOCK_LEVEL_FRAME_COLOR = 5;
    public static final int UNLOCK_LEVEL_NICK_COLOR = 6;
    public static final int UNLOCK_LEVEL_CUSTOM_BANNER = 8;
    public static final int UNLOCK_LEVEL_NICK_GLOW = 9;

    private static final Pattern HEX_PATTERN = Pattern.compile("^#[0-9A-Fa-f]{6}$");

    private static final int[] LEVEL_XP_THRESHOLDS = {
            0, 50, 120, 220, 360, 540, 760, 1050, 1400, 1850
    };

    private static final String[] LEVEL_NAMES = {
            "Yeni İzleyici",
            "Meraklı Seyirci",
            "Aktif Üye",
            "Topluluk Sesi",
            "Sahne Yıldızı",
            "Seri Uzmanı",
            "Parlayan İkon",
            "Kült Kaşif",
            "Efsane Adayı",
            "BLD Efsanesi"
    };

    public record CosmeticItem(
            String code,
            String name,
            String requirementLabel,
            String colorHex,
            List<String> requiredAnyBadges,
            int minBadgeTier,
            int minLevel
    ) {
        public CosmeticItem(String code, String name, String requirementLabel, String colorHex, List<String> requiredAnyBadges) {
            this(code, name, requirementLabel, colorHex, requiredAnyBadges, 1, 0);
        }

        public boolean isUnlockedBy(Set<String> unlockedBadgeCodes) {
            Map<String, Integer> map = unlockedBadgeCodes == null
                    ? Collections.emptyMap()
                    : unlockedBadgeCodes.stream().collect(Collectors.toMap(c -> c, c -> 1, Math::max));
            return isUnlockedBy(map, 1);
        }

        public boolean isUnlockedBy(Map<String, Integer> badgeTiers, int userLevel) {
            if (minLevel > 0 && userLevel >= minLevel) {
                return true;
            }
            if ((requiredAnyBadges == null || requiredAnyBadges.isEmpty()) && minLevel <= 0) {
                return true;
            }
            if (badgeTiers == null || badgeTiers.isEmpty()) {
                return false;
            }
            int neededTier = Math.max(1, minBadgeTier);
            return requiredAnyBadges != null && requiredAnyBadges.stream()
                    .anyMatch(code -> badgeTiers.getOrDefault(code, 0) >= neededTier);
        }
    }

    public record RankInfo(
            int xp,
            int level,
            String levelName,
            int currentLevelFloorXp,
            int nextLevelXp,
            int progressPercent
    ) {}

    public static final List<CosmeticItem> FRAMES = List.of(
            new CosmeticItem("neon_rookie", "Neon Başlangıç", "Seviye 2 (50 XP) veya Bölüm Avcısı / Yorum Ustası gerekir", "#1ed760", List.of("episode_hunter", "comment_master"), 1, 2),
            new CosmeticItem("azure_loyal", "Safir Sadakat", "Sadık Üye rozeti gerekir", "#2979ff", List.of("loyal_member")),
            new CosmeticItem("midnight_owl", "Gece Kuşu Aurası", "Gece Kuşu rozeti gerekir", "#9c6eff", List.of("night_owl")),
            new CosmeticItem("crimson_heart", "Kalp Atışı", "Sevilen Üye veya Kalp Avcısı gerekir", "#ff4081", List.of("beloved_member", "heart_hunter")),
            new CosmeticItem("emerald_treasure", "Zümrüt Hazine", "Hazine Avcısı veya Seri Bitirici gerekir", "#00e676", List.of("treasure_hunter", "series_finisher")),
            new CosmeticItem("aurora_pulse", "Kutup Işıması", "Seviye 4 (220 XP) veya Çok Yönlü Seyirci gerekir", "#38bdf8", List.of("category_nomad"), 1, 4),
            new CosmeticItem("gold_collector", "Altın Koleksiyoncu", "Seviye 6 (540 XP) veya Rozet Koleksiyoncusu gerekir", "#ffb700", List.of("collector"), 1, 6),
            new CosmeticItem("solar_legend", "Efsanevi Alev", "Seviye 8 (1.050 XP) veya Yorum Ustası / Kıdemli Üye / Film Gurmesi Sv.2", "#ff6d00", List.of("comment_master", "veteran_member", "movie_buff"), 2, 8),
            new CosmeticItem("starlight_crown", "Yıldız Işığı", "Seviye 7 (760 XP) veya Sohbet Lideri / Tamamlayıcı Sv.2", "#f472b6", List.of("discussion_starter", "status_keeper"), 2, 7),
            new CosmeticItem("mythic_prism", "Mitik Prizma", "Seviye 10 (1.850 XP) veya Kurucunun Gözdesi / Şans Yıldızı / Mükemmel Koleksiyon", "#ffea00", List.of("founders_favorite", "lucky_star", "perfect_collection"), 1, 10),
            new CosmeticItem("custom_ring", "Özel Renkli Halka", "Seviye 5 (360 XP) veya Sadık Üye Sv.2 gerekir", "#ff4081", List.of("loyal_member"), 2, UNLOCK_LEVEL_FRAME_COLOR)
    );

    public static final List<CosmeticItem> TITLES = List.of(
            new CosmeticItem("title_newcomer", "Yeni Kaşif", "Seviye 2 (50 XP) veya Bölüm Avcısı / İçerik Kaşifi gerekir", "#1ed760", List.of("episode_hunter", "content_explorer"), 1, 2),
            new CosmeticItem("title_night_owl", "Gece Bekçisi", "Gece Kuşu rozeti gerekir", "#9c6eff", List.of("night_owl")),
            new CosmeticItem("title_binge", "Dizi Maratoncusu", "Maratoncu veya Bölüm Avcısı gerekir", "#ff6d00", List.of("marathoner", "episode_hunter")),
            new CosmeticItem("title_critic", "Eleştirmen", "Değerlendirici veya Yorum Ustası gerekir", "#00e5ff", List.of("reviewer", "comment_master")),
            new CosmeticItem("title_beloved", "Topluluk Yıldızı", "Sevilen Üye rozeti gerekir", "#ff4081", List.of("beloved_member")),
            new CosmeticItem("title_finisher", "Seri Bitirici", "Seviye 4 (220 XP) veya Seri Bitirici rozeti gerekir", "#10b981", List.of("series_finisher"), 1, 4),
            new CosmeticItem("title_leader", "Sohbet Lideri", "Seviye 5 (360 XP) veya Sohbet Lideri rozeti gerekir", "#f472b6", List.of("discussion_starter"), 1, 5),
            new CosmeticItem("title_cinephile", "Sinefil", "Seviye 6 (540 XP) veya Film Gurmesi rozeti gerekir", "#f97316", List.of("movie_buff"), 1, 6),
            new CosmeticItem("title_mystery", "Sırlar Kaşifi", "Gizli Kapı, Şifre Çözücü veya Bumerang gerekir", "#b388ff", List.of("secret_door", "cipher_solver", "boomerang")),
            new CosmeticItem("title_collector", "Rozet Koleksiyoncusu", "Seviye 6 (540 XP) veya Rozet Koleksiyoncusu gerekir", "#ffb700", List.of("collector"), 1, 6),
            new CosmeticItem("title_legend", "BLD Efsanesi", "Seviye 8 (1.050 XP) veya Yorum Ustası / Kıdemli Üye Sv.3", "#ffab00", List.of("comment_master", "veteran_member"), 3, 8),
            new CosmeticItem("title_chosen", "Seçilmiş Üye", "Kurucunun Gözdesi veya Şans Yıldızı gerekir", "#ffd700", List.of("founders_favorite", "lucky_star")),
            new CosmeticItem("title_grandmaster", "Büyük Usta", "Seviye 10 (1.850 XP) veya Mükemmel Koleksiyon / Koleksiyoncu Sv.3", "#ffea00", List.of("perfect_collection", "collector"), 3, 10)
    );

    public static final List<CosmeticItem> BANNER_THEMES = List.of(
            new CosmeticItem("emerald_aurora", "Zümrüt Aurora", "Seviye 2 (50 XP) veya İçerik Kaşifi gerekir", "#1ed760", List.of("content_explorer"), 1, 2),
            new CosmeticItem("midnight_cosmos", "Gece Kozmosu", "Seviye 3 (120 XP) veya Gece Kuşu gerekir", "#7c4dff", List.of("night_owl"), 1, 3),
            new CosmeticItem("crimson_velvet", "Kızıl Kadife", "Seviye 4 (220 XP) veya Kalp Avcısı gerekir", "#f43f5e", List.of("heart_hunter"), 1, 4),
            new CosmeticItem("cyber_sunset", "Siber Gün Batımı", "Seviye 5 (360 XP) veya Maratoncu gerekir", "#f97316", List.of("marathoner"), 1, 5),
            new CosmeticItem("royal_gold", "Kraliyet Altını", "Seviye 7 (760 XP) veya Koleksiyoncu gerekir", "#ffb700", List.of("collector"), 1, 7),
            new CosmeticItem("custom_gradient", "Özel Gradyan Oluşturucu", "Seviye 8 (1.050 XP) veya Koleksiyoncu Sv.2 gerekir", "#38bdf8", List.of("collector"), 2, UNLOCK_LEVEL_CUSTOM_BANNER)
    );

    public static final Map<String, CosmeticItem> FRAME_BY_CODE = FRAMES.stream()
            .collect(Collectors.toMap(CosmeticItem::code, Function.identity()));

    public static final Map<String, CosmeticItem> TITLE_BY_CODE = TITLES.stream()
            .collect(Collectors.toMap(CosmeticItem::code, Function.identity()));

    public static final Map<String, CosmeticItem> BANNER_BY_CODE = BANNER_THEMES.stream()
            .collect(Collectors.toMap(CosmeticItem::code, Function.identity()));

    public static int computeTotalXp(Map<String, Integer> unlockedTiers) {
        if (unlockedTiers == null || unlockedTiers.isEmpty()) return 0;
        int total = 0;
        for (Map.Entry<String, Integer> e : unlockedTiers.entrySet()) {
            BadgeDefinition def = BadgeCatalog.BY_CODE.get(e.getKey());
            if (def == null) continue;
            total += def.xpUpToTier(Math.max(1, e.getValue()));
        }
        return total;
    }

    public static RankInfo computeRankInfo(int totalXp) {
        int safeXp = Math.max(0, totalXp);
        int level = 1;
        int floorXp = 0;
        int nextXp = LEVEL_XP_THRESHOLDS[1];

        for (int i = 1; i < LEVEL_XP_THRESHOLDS.length; i++) {
            if (safeXp >= LEVEL_XP_THRESHOLDS[i]) {
                level = i + 1;
                floorXp = LEVEL_XP_THRESHOLDS[i];
                nextXp = (i + 1 < LEVEL_XP_THRESHOLDS.length)
                        ? LEVEL_XP_THRESHOLDS[i + 1]
                        : floorXp + 450;
            } else {
                nextXp = LEVEL_XP_THRESHOLDS[i];
                break;
            }
        }

        if (level >= LEVEL_XP_THRESHOLDS.length) {
            int baseHigh = LEVEL_XP_THRESHOLDS[LEVEL_XP_THRESHOLDS.length - 1];
            int extraLevels = (safeXp - baseHigh) / 450;
            level = LEVEL_XP_THRESHOLDS.length + extraLevels;
            floorXp = baseHigh + extraLevels * 450;
            nextXp = floorXp + 450;
        }

        String name = level <= LEVEL_NAMES.length
                ? LEVEL_NAMES[level - 1]
                : "BLD Üstadı Lv." + level;
        int span = Math.max(1, nextXp - floorXp);
        int pct = Math.max(0, Math.min(100, Math.round(((safeXp - floorXp) * 100.0f) / span)));
        return new RankInfo(safeXp, level, name, floorXp, nextXp, pct);
    }

    public static int xpForLevel(int level) {
        if (level <= 1) return 0;
        int idx = level - 1;
        if (idx < LEVEL_XP_THRESHOLDS.length) {
            return LEVEL_XP_THRESHOLDS[idx];
        }
        int baseHigh = LEVEL_XP_THRESHOLDS[LEVEL_XP_THRESHOLDS.length - 1];
        return baseHigh + (level - LEVEL_XP_THRESHOLDS.length) * 450;
    }

    public static String sanitizeHexColor(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String trimmed = raw.trim();
        return HEX_PATTERN.matcher(trimmed).matches() ? trimmed.toLowerCase(Locale.ROOT) : null;
    }
}
