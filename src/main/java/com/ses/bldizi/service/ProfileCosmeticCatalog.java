package com.ses.bldizi.service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

public final class ProfileCosmeticCatalog {

    private ProfileCosmeticCatalog() {
    }

    public record CosmeticItem(
            String code,
            String name,
            String requirementLabel,
            String colorHex,
            List<String> requiredAnyBadges
    ) {
        public boolean isUnlockedBy(Set<String> unlockedBadgeCodes) {
            if (requiredAnyBadges == null || requiredAnyBadges.isEmpty()) {
                return true;
            }
            if (unlockedBadgeCodes == null || unlockedBadgeCodes.isEmpty()) {
                return false;
            }
            return requiredAnyBadges.stream().anyMatch(unlockedBadgeCodes::contains);
        }
    }

    public static final List<CosmeticItem> FRAMES = List.of(
            new CosmeticItem("neon_rookie", "Neon Başlangıç", "İlk Adım rozeti gerekir", "#1ed760", List.of("first_step")),
            new CosmeticItem("azure_loyal", "Safir Sadakat", "Sadık Üye rozeti gerekir", "#2979ff", List.of("loyal_member")),
            new CosmeticItem("midnight_owl", "Gece Kuşu Aurası", "Gece Kuşu rozeti gerekir", "#9c6eff", List.of("night_owl")),
            new CosmeticItem("crimson_heart", "Kalp Atışı", "Sevilen Üye veya Kalp Avcısı rozeti gerekir", "#ff4081", List.of("beloved_member", "heart_hunter")),
            new CosmeticItem("emerald_treasure", "Zümrüt Hazine", "Hazine Avcısı rozeti gerekir", "#00e676", List.of("treasure_hunter")),
            new CosmeticItem("gold_collector", "Altın Koleksiyoncu", "Koleksiyoncu rozeti gerekir", "#ffb700", List.of("collector")),
            new CosmeticItem("solar_legend", "Efsanevi Alev", "Efsane Katkıcı veya Kıdemli Üye rozeti gerekir", "#ff6d00", List.of("legend_contributor", "veteran_member")),
            new CosmeticItem("mythic_prism", "Mitik Prizma", "Kurucunun Gözdesi, Şans Yıldızı veya Mükemmel Koleksiyon gerekir", "#ffea00", List.of("founders_favorite", "lucky_star", "perfect_collection", "badge_master"))
    );

    public static final List<CosmeticItem> TITLES = List.of(
            new CosmeticItem("title_newcomer", "Yeni Kaşif", "İlk Adım rozeti gerekir", "#1ed760", List.of("first_step")),
            new CosmeticItem("title_night_owl", "Gece Bekçisi", "Gece Kuşu rozeti gerekir", "#9c6eff", List.of("night_owl")),
            new CosmeticItem("title_binge", "Dizi Maratoncusu", "Maratoncu veya Bölüm Avcısı rozeti gerekir", "#ff6d00", List.of("marathoner", "episode_hunter")),
            new CosmeticItem("title_critic", "Eleştirmen", "Değerlendirici veya Yorum Ustası rozeti gerekir", "#00e5ff", List.of("reviewer", "comment_master")),
            new CosmeticItem("title_beloved", "Topluluk Yıldızı", "Sevilen Üye rozeti gerekir", "#ff4081", List.of("beloved_member")),
            new CosmeticItem("title_mystery", "Sırlar Kaşifi", "Gizli Kapı veya Şifre Çözücü rozeti gerekir", "#b388ff", List.of("secret_door", "cipher_solver")),
            new CosmeticItem("title_collector", "Rozet Koleksiyoncusu", "Koleksiyoncu rozeti gerekir", "#ffb700", List.of("collector")),
            new CosmeticItem("title_legend", "BL Dizi Efsanesi", "Efsane Katkıcı veya Kıdemli Üye rozeti gerekir", "#ffab00", List.of("legend_contributor", "veteran_member")),
            new CosmeticItem("title_chosen", "Seçilmiş Üye", "Kurucunun Gözdesi veya Şans Yıldızı rozeti gerekir", "#ffd700", List.of("founders_favorite", "lucky_star")),
            new CosmeticItem("title_grandmaster", "Büyük Usta", "Mükemmel Koleksiyon veya Rozet Ustası gerekir", "#ffea00", List.of("perfect_collection", "badge_master"))
    );

    public static final Map<String, CosmeticItem> FRAME_BY_CODE = FRAMES.stream()
            .collect(Collectors.toMap(CosmeticItem::code, Function.identity()));

    public static final Map<String, CosmeticItem> TITLE_BY_CODE = TITLES.stream()
            .collect(Collectors.toMap(CosmeticItem::code, Function.identity()));
}
