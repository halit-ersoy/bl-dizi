package com.ses.bldizi.service;

import com.ses.bldizi.model.BadgeDefinition;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

public final class BadgeCatalog {

    private BadgeCatalog() {
    }

    public static final List<BadgeDefinition> ALL_BADGES = List.of(
            new BadgeDefinition("first_step", "İlk Adım", "Siteye kayıt olan kullanıcılara verilir.",
                    "GENEL", "COMMON", "fa-shoe-prints", "#1ed760", 1, false, false, 1),
            new BadgeDefinition("loyal_member", "Sadık Üye", "30 farklı gün siteye giriş yapanlara verilir.",
                    "GENEL", "RARE", "fa-calendar-check", "#2979ff", 30, false, false, 2),
            new BadgeDefinition("veteran_member", "Kıdemli Üye", "Üyeliğinin üzerinden 1 yıl geçenlere verilir.",
                    "GENEL", "EPIC", "fa-hourglass-half", "#b388ff", 365, false, false, 3),
            new BadgeDefinition("comment_master", "Yorum Ustası", "Toplam 100 yorum yapanlara verilir.",
                    "TOPLULUK", "RARE", "fa-comments", "#00e5ff", 100, false, false, 4),
            new BadgeDefinition("legend_contributor", "Efsane Katkıcı", "Toplam 500 yorum yapanlara verilir.",
                    "TOPLULUK", "LEGENDARY", "fa-feather-pointed", "#ffab00", 500, false, false, 5),
            new BadgeDefinition("beloved_member", "Sevilen Üye", "Yorumları toplam 100 beğeni alanlara verilir.",
                    "TOPLULUK", "EPIC", "fa-heart-pulse", "#ff4081", 100, false, false, 6),
            new BadgeDefinition("night_owl", "Gece Kuşu", "20 farklı gün 00.00–05.00 arasında aktif olanlara verilir.",
                    "GENEL", "RARE", "fa-moon", "#7c4dff", 20, false, false, 7),
            new BadgeDefinition("fast_fingers", "Hızlı Parmaklar", "Bir günde 10 farklı içeriğe yorum yapanlara verilir.",
                    "TOPLULUK", "EPIC", "fa-bolt", "#ffd600", 10, false, false, 8),
            new BadgeDefinition("silent_follower", "Sessiz Takipçi", "30 farklı gün giriş yapıp hiç yorum yapmadan içerik keşfedenlere verilir.",
                    "KESIF", "EPIC", "fa-user-secret", "#90a4ae", 30, false, false, 9),
            new BadgeDefinition("lucky_star", "Şans Yıldızı", "Özel etkinliklerde rastgele seçilen kullanıcılara verilir.",
                    "OZEL", "MYTHIC", "fa-star", "#ffd700", 1, false, true, 10),
            new BadgeDefinition("heart_hunter", "Kalp Avcısı", "50 farklı içeriği favorilerine ekleyenlere verilir.",
                    "IZLEME", "RARE", "fa-heart", "#ff5252", 50, false, false, 11),
            new BadgeDefinition("treasure_hunter", "Hazine Avcısı", "Sitedeki gizli görevleri tamamlayanlara verilir.",
                    "GIZEM", "LEGENDARY", "fa-gem", "#00e676", 3, true, false, 12),
            new BadgeDefinition("curious_eyes", "Meraklı Gözler", "Aynı içeriği 10 kez ziyaret edenlere verilir.",
                    "KESIF", "RARE", "fa-eye", "#448aff", 10, false, false, 13),
            new BadgeDefinition("mysterious_member", "Gizemli Üye", "7 gün boyunca her gün farklı bir içerik keşfedenlere verilir.",
                    "KESIF", "RARE", "fa-mask", "#ab47bc", 7, false, false, 14),
            new BadgeDefinition("collector", "Koleksiyoncu", "En az 20 farklı rozet kazananlara verilir.",
                    "GENEL", "EPIC", "fa-award", "#ffb700", 20, false, false, 15),
            new BadgeDefinition("episode_hunter", "Bölüm Avcısı", "Toplam 100 bölüm izleyenlere verilir.",
                    "IZLEME", "RARE", "fa-tv", "#26c6da", 100, false, false, 16),
            new BadgeDefinition("marathoner", "Maratoncu", "Bir gün içerisinde 10 bölüm izleyenlere verilir.",
                    "IZLEME", "EPIC", "fa-fire", "#ff6d00", 10, false, false, 17),
            new BadgeDefinition("first_discovery", "İlk Keşif", "Yeni eklenen bir içeriği ilk keşfedenlere verilir.",
                    "KESIF", "EPIC", "fa-compass", "#1de9b6", 1, false, false, 18),
            new BadgeDefinition("keyboard_monster", "Klavye Canavarı", "100 farklı yorumu beğenenlere verilir.",
                    "TOPLULUK", "RARE", "fa-keyboard", "#40c4ff", 100, false, false, 19),
            new BadgeDefinition("badge_master", "Rozet Ustası", "50 farklı rozet kazananlara verilir.",
                    "OZEL", "MYTHIC", "fa-medal", "#ffd740", 50, false, true, 20),
            new BadgeDefinition("perfect_collection", "Mükemmel Koleksiyon", "Mevcut tüm ortak rozetleri kazananlara verilir.",
                    "OZEL", "MYTHIC", "fa-crown", "#ffea00", 1, false, true, 21),
            new BadgeDefinition("content_explorer", "İçerik Kaşifi", "250 farklı içerik görüntüleyenlere verilir.",
                    "KESIF", "LEGENDARY", "fa-earth-asia", "#00bfa5", 250, false, false, 22),
            new BadgeDefinition("spoiler_hunter", "Spoiler Avcısı", "Spoiler uyarısı içeren 20 farklı yorum yazanlara verilir.",
                    "TOPLULUK", "RARE", "fa-triangle-exclamation", "#ff7043", 20, false, false, 23),
            new BadgeDefinition("social_butterfly", "Sosyal Kelebek", "10 farklı kullanıcıyla etkileşim kuranlara verilir.",
                    "TOPLULUK", "RARE", "fa-users", "#f06292", 10, false, false, 24),
            new BadgeDefinition("one_more_episode", "Son Bir Bölüm", "Gece 03.00'ten sonra bölüm izleyenlere verilir.",
                    "IZLEME", "RARE", "fa-mug-hot", "#8c9eff", 1, false, false, 25),
            new BadgeDefinition("im_here", "Ben Buradayım", "Bir günde 10 kez farklı zamanlarda siteye giriş yapanlara verilir.",
                    "GENEL", "EPIC", "fa-hand-sparkles", "#69f0ae", 10, false, false, 26),
            new BadgeDefinition("too_many_favorites", "Favorim Çok", "100 farklı içeriği favorilerine ekleyenlere verilir.",
                    "IZLEME", "EPIC", "fa-bookmark", "#ff4081", 100, false, false, 27),
            new BadgeDefinition("died_of_curiosity", "Meraktan Öldüm", "20 farklı içeriğin detay sayfasını inceleyenlere verilir.",
                    "KESIF", "COMMON", "fa-magnifying-glass", "#4fc3f7", 20, false, false, 28),
            new BadgeDefinition("secret_door", "Gizli Kapı", "Özel olarak belirlenmiş gizli bir sayfayı bulanlara verilir.",
                    "GIZEM", "EPIC", "fa-door-open", "#b388ff", 1, true, false, 29),
            new BadgeDefinition("cipher_solver", "Şifre Çözücü", "Sitedeki özel şifreyi çözenlere verilir.",
                    "GIZEM", "LEGENDARY", "fa-key", "#ffd700", 1, true, false, 30),
            new BadgeDefinition("new_year_first", "Yeni Yılın İlk Üyesi", "Yeni yılın ilk günü giriş yapanlara verilir.",
                    "OZEL", "LEGENDARY", "fa-champagne-glasses", "#ffab40", 1, false, true, 31),
            new BadgeDefinition("year_end_guest", "Yılın Son Misafiri", "Yılın son günü giriş yapanlara verilir.",
                    "OZEL", "LEGENDARY", "fa-wand-magic-sparkles", "#ea80fc", 1, false, true, 32),
            new BadgeDefinition("like_clockwork", "Saat Gibi", "12 farklı ayın tamamında düzenli aktiflik gösterenlere verilir.",
                    "GENEL", "LEGENDARY", "fa-clock", "#00e5ff", 12, false, false, 33),
            new BadgeDefinition("founders_favorite", "Kurucunun Gözdesi", "Kurucunun takip ettiği kişilere verilir.",
                    "OZEL", "MYTHIC", "fa-crown", "#ffd700", 1, false, true, 34),
            new BadgeDefinition("request_hunter", "İstek Avcısı", "İsteklerde 50 farklı içerik isteğinde bulunana verilir.",
                    "TOPLULUK", "EPIC", "fa-clapperboard", "#ff5252", 50, false, false, 35),
            new BadgeDefinition("reviewer", "Değerlendirici", "100 dizi değerlendirene verilir.",
                    "IZLEME", "EPIC", "fa-star-half-stroke", "#ffc400", 100, false, false, 36),
            new BadgeDefinition("dropper", "Yarımcı", "10 dan fazla diziyi yarım bırakanlara verilir.",
                    "IZLEME", "RARE", "fa-person-walking-arrow-right", "#ff8a65", 11, false, false, 37)
    );

    public static final Map<String, BadgeDefinition> BY_CODE = ALL_BADGES.stream()
            .collect(Collectors.toMap(BadgeDefinition::code, Function.identity()));
}
