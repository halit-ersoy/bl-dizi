package com.ses.bldizi.service;

import com.ses.bldizi.model.BadgeDefinition;
import com.ses.bldizi.model.Person;
import com.ses.bldizi.repository.BadgeRepository;
import com.ses.bldizi.repository.PersonRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
@SuppressWarnings({"SqlResolve", "SqlNoDataSourceInspection"})
public class BadgeService {

    public static final ZoneId TR_ZONE = ZoneId.of("Europe/Istanbul");
    private static final String CIPHER_ANSWER = "BLDIZI";

    private final BadgeRepository badgeRepository;
    private final PersonRepository personRepository;
    private final JdbcTemplate jdbcTemplate;

    public BadgeService(BadgeRepository badgeRepository,
                        PersonRepository personRepository,
                        JdbcTemplate jdbcTemplate) {
        this.badgeRepository = badgeRepository;
        this.personRepository = personRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<Map<String, Object>> recordActivityPing(UUID userId) {
        if (userId == null) return Collections.emptyList();

        ZonedDateTime nowTr = ZonedDateTime.now(TR_ZONE);
        LocalDate today = nowTr.toLocalDate();
        int hour = nowTr.getHour();
        boolean isNightHour = hour >= 0 && hour < 5;

        try {
            LocalDate lastDate = badgeRepository.getLatestActivityDate(userId);
            if (lastDate != null && ChronoUnit.DAYS.between(lastDate, today) >= 30) {
                badgeRepository.recordUniqueEvent(userId, "BOOMERANG", today.toString());
            }
            Optional<Person> personOpt = personRepository.findById(userId);
            if (personOpt.isPresent() && personOpt.get().getCreatedAt() != null) {
                LocalDate createdDate = personOpt.get().getCreatedAt().atZone(TR_ZONE).toLocalDate();
                if (today.getYear() > createdDate.getYear()
                        && today.getMonthValue() == createdDate.getMonthValue()
                        && today.getDayOfMonth() == createdDate.getDayOfMonth()) {
                    badgeRepository.recordUniqueEvent(userId, "ANNIVERSARY_SPARK", today.toString());
                }
            }
            badgeRepository.recordDailyPing(userId, today, isNightHour);
            if (today.getMonthValue() == 1 && today.getDayOfMonth() == 1) {
                badgeRepository.recordUniqueEvent(userId, "NEW_YEAR_FIRST", today.toString());
            }
            if (today.getMonthValue() == 12 && today.getDayOfMonth() == 31) {
                badgeRepository.recordUniqueEvent(userId, "YEAR_END_GUEST", today.toString());
            }
        } catch (Exception ignored) {}

        evaluateUserBadges(userId);
        return getPendingNotifications(userId);
    }

    public List<Map<String, Object>> recordContentVisitAndEvaluate(UUID userId, UUID contentId, String contentType) {
        if (userId == null || contentId == null) return Collections.emptyList();
        try {
            badgeRepository.recordContentVisit(userId, contentId, contentType);
        } catch (Exception ignored) {}
        evaluateUserBadges(userId);
        return getPendingNotifications(userId);
    }

    public List<Map<String, Object>> recordEpisodeOrMovieWatchAndEvaluate(UUID userId, UUID contentId) {
        if (userId == null || contentId == null) return Collections.emptyList();
        try {
            ZonedDateTime nowTr = ZonedDateTime.now(TR_ZONE);
            int hour = nowTr.getHour();
            int isEp = queryInt("SELECT COUNT(*) FROM Episode WHERE ID = ?", contentId.toString());
            if (isEp > 0 && hour >= 3 && hour < 6) {
                badgeRepository.recordUniqueEvent(userId, "ONE_MORE_EPISODE_" + contentId, contentId.toString());
            }
            badgeRepository.recordContentVisit(userId, contentId, isEp > 0 ? "episode" : "movie");
        } catch (Exception ignored) {}

        evaluateUserBadges(userId);
        return getPendingNotifications(userId);
    }

    public Map<String, Object> triggerSecretDoor(UUID userId) {
        if (userId == null) {
            return Map.of("success", false, "message", "Oturum açmanız gerekiyor.");
        }
        badgeRepository.recordUniqueEvent(userId, "SECRET_DOOR", "visited");
        badgeRepository.recordUniqueEvent(userId, "TREASURE_TASK_1", "secret_door");
        evaluateUserBadges(userId);
        return Map.of(
                "success", true,
                "message", "Gizli Kapı keşfedildi!",
                "newlyUnlocked", getPendingNotifications(userId)
        );
    }

    public Map<String, Object> solveCipher(UUID userId, String attempt) {
        if (userId == null) {
            return Map.of("success", false, "message", "Oturum açmanız gerekiyor.");
        }
        String normalized = attempt == null ? "" : attempt.trim().toUpperCase(Locale.ROOT).replaceAll("[\\s\\-?]+", "");
        if (!CIPHER_ANSWER.equals(normalized) && !"BLDIZI2026".equals(normalized)
                && !"BLD".equals(normalized) && !"BLD2026".equals(normalized)
                && !"WHODATIDOLS".equals(normalized) && !"WDI2026".equals(normalized) && !"IDOLS".equals(normalized)) {
            return Map.of("success", false, "message", "Şifre yanlış! İpuçlarını tekrar kontrol et.");
        }
        badgeRepository.recordUniqueEvent(userId, "CIPHER_SOLVER", normalized);
        badgeRepository.recordUniqueEvent(userId, "TREASURE_TASK_2", "cipher");
        evaluateUserBadges(userId);
        return Map.of(
                "success", true,
                "message", "Tebrikler! Şifreyi çözdün!",
                "newlyUnlocked", getPendingNotifications(userId)
        );
    }

    public Map<String, Object> claimTreasureStep(UUID userId, String stepKey) {
        if (userId == null) {
            return Map.of("success", false, "message", "Oturum açmanız gerekiyor.");
        }
        String sanitized = (stepKey == null || stepKey.isBlank()) ? "TREASURE_TASK_3" : "TREASURE_TASK_" + stepKey.trim().toUpperCase(Locale.ROOT);
        if (sanitized.length() > 50) sanitized = sanitized.substring(0, 50);
        badgeRepository.recordUniqueEvent(userId, sanitized, "claimed");
        evaluateUserBadges(userId);
        return Map.of(
                "success", true,
                "message", "Gizli hazine adımı tamamlandı!",
                "newlyUnlocked", getPendingNotifications(userId)
        );
    }

    private Map<String, Integer> loadUnlockedTiers(UUID userId) {
        Map<String, Integer> tiers = badgeRepository.getUnlockedBadgeTiers(userId);
        if (tiers == null) {
            tiers = new HashMap<>();
        }
        if (tiers.isEmpty()) {
            Set<String> legacyCodes = badgeRepository.getUnlockedBadgeCodes(userId);
            if (legacyCodes != null && !legacyCodes.isEmpty()) {
                Map<String, Integer> copy = new HashMap<>();
                for (String c : legacyCodes) {
                    copy.put(c, 1);
                }
                return copy;
            }
        }
        return new HashMap<>(tiers);
    }

    private boolean unlockTierCompatible(UUID userId, String code, int targetTier) {
        if (targetTier <= 1) {
            return badgeRepository.unlockBadge(userId, code);
        }
        return badgeRepository.unlockBadgeTier(userId, code, targetTier);
    }

    public List<String> evaluateUserBadges(UUID userId) {
        if (userId == null) return Collections.emptyList();
        badgeRepository.ensureSchema();

        Map<String, Integer> progress = computeProgressMap(userId);
        Map<String, Integer> unlockedTiers = loadUnlockedTiers(userId);
        Set<String> revoked = badgeRepository.getRevokedBadgeCodes(userId);
        List<String> newlyUnlocked = new ArrayList<>();

        for (BadgeDefinition def : BadgeCatalog.ALL_BADGES) {
            if (isMetaBadge(def.code())) continue;
            if (revoked.contains(def.code())) continue;
            int current = progress.getOrDefault(def.code(), 0);
            int targetTier = def.tierForValue(current);
            int currentTier = unlockedTiers.getOrDefault(def.code(), 0);
            if (targetTier > currentTier) {
                if (unlockTierCompatible(userId, def.code(), targetTier)) {
                    unlockedTiers.put(def.code(), targetTier);
                    newlyUnlocked.add(def.code());
                }
            }
        }

        BadgeDefinition collectorDef = BadgeCatalog.BY_CODE.get("collector");
        if (collectorDef != null && !revoked.contains("collector")) {
            int totalUnlockedCount = unlockedTiers.size();
            int targetTier = collectorDef.tierForValue(totalUnlockedCount);
            int currentTier = unlockedTiers.getOrDefault("collector", 0);
            if (targetTier > currentTier) {
                if (unlockTierCompatible(userId, "collector", targetTier)) {
                    unlockedTiers.put("collector", targetTier);
                    newlyUnlocked.add("collector");
                }
            }
        }

        boolean allCommonUnlocked = BadgeCatalog.ALL_BADGES.stream()
                .filter(b -> !b.special() && !"perfect_collection".equals(b.code()))
                .allMatch(b -> unlockedTiers.containsKey(b.code()));
        if (allCommonUnlocked && !unlockedTiers.containsKey("perfect_collection") && !revoked.contains("perfect_collection")) {
            if (unlockTierCompatible(userId, "perfect_collection", 1)) {
                unlockedTiers.put("perfect_collection", 1);
                newlyUnlocked.add("perfect_collection");
            }
        }

        return newlyUnlocked;
    }

    public Map<String, Object> getBadgesForProfile(UUID userId) {
        if (userId == null) {
            return Collections.emptyMap();
        }
        evaluateUserBadges(userId);

        Map<String, Integer> progress = computeProgressMap(userId);
        List<Map<String, Object>> unlockedRows = badgeRepository.getUserBadgesRaw(userId);

        Map<String, Map<String, Object>> unlockedByCode = new HashMap<>();
        Map<String, Integer> unlockedTiers = new HashMap<>();
        for (Map<String, Object> r : unlockedRows) {
            String code = String.valueOf(r.get("BadgeCode"));
            unlockedByCode.put(code, r);
            int tier = r.get("CurrentTier") instanceof Number n ? Math.max(1, n.intValue()) : 1;
            unlockedTiers.put(code, tier);
        }

        int unlockedCount = unlockedByCode.size();
        progress.put("collector", unlockedCount);

        long commonTotal = BadgeCatalog.ALL_BADGES.stream()
                .filter(b -> !b.special() && !"perfect_collection".equals(b.code()))
                .count();
        long commonUnlocked = BadgeCatalog.ALL_BADGES.stream()
                .filter(b -> !b.special() && !"perfect_collection".equals(b.code()))
                .filter(b -> unlockedByCode.containsKey(b.code()))
                .count();
        progress.put("perfect_collection", unlockedByCode.containsKey("perfect_collection") ? 1 : (int) ((commonUnlocked * 100) / Math.max(1, commonTotal)));

        int totalXp = ProfileCosmeticCatalog.computeTotalXp(unlockedTiers);
        ProfileCosmeticCatalog.RankInfo rankInfo = ProfileCosmeticCatalog.computeRankInfo(totalXp);

        List<Map<String, Object>> items = new ArrayList<>();
        List<Map<String, Object>> showcased = new ArrayList<>();
        int unlockedTiersTotal = 0;
        int possibleTiersTotal = 0;

        for (BadgeDefinition def : BadgeCatalog.ALL_BADGES) {
            Map<String, Object> row = unlockedByCode.get(def.code());
            boolean isUnlocked = row != null;
            int currentTier = isUnlocked ? unlockedTiers.getOrDefault(def.code(), 1) : 0;
            int maxTier = def.maxTier();
            possibleTiersTotal += maxTier;
            unlockedTiersTotal += Math.min(maxTier, currentTier);

            boolean isShowcased = isUnlocked && (Boolean.TRUE.equals(row.get("IsShowcased"))
                    || (row.get("IsShowcased") instanceof Number n && n.intValue() == 1));

            int nextTierIndex = Math.min(maxTier, currentTier + 1);
            BadgeDefinition.TierSpec currentSpec = isUnlocked ? def.specForTier(currentTier) : def.specForTier(1);
            BadgeDefinition.TierSpec nextSpec = def.specForTier(nextTierIndex);

            int rawVal = progress.getOrDefault(def.code(), isUnlocked ? currentSpec.targetValue() : 0);
            int target = "perfect_collection".equals(def.code()) && !isUnlocked
                    ? 100
                    : (currentTier >= maxTier ? currentSpec.targetValue() : nextSpec.targetValue());
            int current = (isUnlocked && currentTier >= maxTier) ? target : Math.min(target, Math.max(rawVal, isUnlocked ? currentSpec.targetValue() : 0));
            int pct = target > 0 ? Math.min(100, Math.round((current * 100.0f) / target)) : (isUnlocked ? 100 : 0);

            List<Map<String, Object>> tiersPayload = new ArrayList<>();
            for (BadgeDefinition.TierSpec ts : def.tiers()) {
                Map<String, Object> tm = new LinkedHashMap<>();
                tm.put("tier", ts.tier());
                tm.put("title", ts.title());
                tm.put("description", ts.description());
                tm.put("targetValue", ts.targetValue());
                tm.put("colorHex", ts.colorHex());
                tm.put("xp", ts.xp());
                tm.put("unlocked", currentTier >= ts.tier());
                tiersPayload.add(tm);
            }

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("code", def.code());
            item.put("name", def.name());
            item.put("description", (def.secret() && !isUnlocked)
                    ? "Gizli başarım — siteyi keşfederek açabilirsiniz."
                    : (def.isTiered() && currentTier > 0 ? currentSpec.description() : def.description()));
            item.put("category", def.category());
            item.put("rarity", def.rarity());
            item.put("icon", def.icon());
            item.put("colorHex", isUnlocked ? currentSpec.colorHex() : def.colorHex());
            item.put("targetValue", target);
            item.put("currentValue", current);
            item.put("progressPercent", pct);
            item.put("unlocked", isUnlocked);
            item.put("showcased", isShowcased);
            item.put("secret", def.secret());
            item.put("special", def.special());
            item.put("tiered", def.isTiered());
            item.put("currentTier", currentTier);
            item.put("maxTier", maxTier);
            item.put("tierTitle", currentTier > 0 ? currentSpec.title() : nextSpec.title());
            item.put("nextTierTitle", currentTier < maxTier ? nextSpec.title() : null);
            item.put("earnedXp", def.xpUpToTier(currentTier));
            item.put("tiers", tiersPayload);

            if (isUnlocked && row.get("UnlockedAt") != null) {
                Object ts = row.get("UnlockedAt");
                if (ts instanceof java.sql.Timestamp t) {
                    item.put("unlockedAt", t.toInstant().toString());
                } else {
                    item.put("unlockedAt", ts.toString());
                }
            } else {
                item.put("unlockedAt", null);
            }

            items.add(item);
            if (isShowcased) {
                showcased.add(item);
            }
        }

        int totalCount = BadgeCatalog.ALL_BADGES.size();
        int completionPercent = totalCount > 0 ? Math.round((unlockedCount * 100.0f) / totalCount) : 0;

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("unlockedCount", unlockedCount);
        result.put("totalCount", totalCount);
        result.put("unlockedTiersCount", unlockedTiersTotal);
        result.put("totalTiersCount", possibleTiersTotal);
        result.put("completionPercent", completionPercent);
        result.put("xp", rankInfo.xp());
        result.put("level", rankInfo.level());
        result.put("levelName", rankInfo.levelName());
        result.put("currentLevelFloorXp", rankInfo.currentLevelFloorXp());
        result.put("nextLevelXp", rankInfo.nextLevelXp());
        result.put("levelProgressPercent", rankInfo.progressPercent());
        result.put("showcased", showcased);
        result.put("items", items);
        return result;
    }

    public List<Map<String, Object>> getPendingNotifications(UUID userId) {
        if (userId == null) return Collections.emptyList();
        List<Map<String, Object>> rows = badgeRepository.getUnnotifiedBadges(userId);
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            String code = String.valueOf(r.get("BadgeCode"));
            BadgeDefinition def = BadgeCatalog.BY_CODE.get(code);
            if (def == null) continue;
            int tier = r.get("CurrentTier") instanceof Number n ? Math.max(1, n.intValue()) : 1;
            BadgeDefinition.TierSpec spec = def.specForTier(tier);

            Map<String, Object> dto = new LinkedHashMap<>();
            dto.put("code", def.code());
            dto.put("name", def.isTiered() ? def.name() + " • Sv." + tier : def.name());
            dto.put("tierTitle", spec.title());
            dto.put("tier", tier);
            dto.put("maxTier", def.maxTier());
            dto.put("tiered", def.isTiered());
            dto.put("xp", spec.xp());
            dto.put("description", spec.description());
            dto.put("rarity", def.rarity());
            dto.put("icon", def.icon());
            dto.put("colorHex", spec.colorHex());
            dto.put("category", def.category());
            list.add(dto);
        }
        return list;
    }

    public void acknowledgeNotifications(UUID userId, List<String> codes) {
        if (userId == null || codes == null || codes.isEmpty()) return;
        badgeRepository.markBadgesNotified(userId, codes);
    }

    public boolean toggleShowcase(UUID userId, String badgeCode) {
        return badgeRepository.toggleShowcaseBadge(userId, badgeCode);
    }

    public Map<String, Object> getCosmeticsForUser(UUID userId, String selectedFrame, String selectedTitle) {
        return getCosmeticsForUser(userId, selectedFrame, selectedTitle, null, null, null, null, null, null);
    }

    public Map<String, Object> getCosmeticsForUser(UUID userId, Person person) {
        if (person == null) {
            return getCosmeticsForUser(userId, null, null, null, null, null, null, null, null);
        }
        return getCosmeticsForUser(userId,
                person.getAvatarFrame(), person.getProfileTitle(), person.getFrameColor(),
                person.getBannerTheme(), person.getBannerColor1(), person.getBannerColor2(),
                person.getNickColor(), person.getNickGlow());
    }

    public Map<String, Object> getCosmeticsForUser(UUID userId,
                                                   String selectedFrame,
                                                   String selectedTitle,
                                                   String selectedFrameColor,
                                                   String selectedBannerTheme,
                                                   String selectedBannerColor1,
                                                   String selectedBannerColor2,
                                                   String selectedNickColor,
                                                   String selectedNickGlow) {
        Map<String, Integer> unlockedTiers = userId != null ? loadUnlockedTiers(userId) : Collections.emptyMap();
        int totalXp = ProfileCosmeticCatalog.computeTotalXp(unlockedTiers);
        ProfileCosmeticCatalog.RankInfo rank = ProfileCosmeticCatalog.computeRankInfo(totalXp);
        int userLevel = rank.level();

        List<Map<String, Object>> framesList = new ArrayList<>();
        String resolvedActiveFrame = null;
        for (ProfileCosmeticCatalog.CosmeticItem item : ProfileCosmeticCatalog.FRAMES) {
            boolean isUnlocked = item.isUnlockedBy(unlockedTiers, userLevel);
            boolean isSelected = isUnlocked && item.code().equals(selectedFrame);
            if (isSelected) resolvedActiveFrame = item.code();
            framesList.add(mapCosmeticDto(item, isUnlocked, isSelected));
        }

        List<Map<String, Object>> titlesList = new ArrayList<>();
        Map<String, Object> resolvedActiveTitle = null;
        for (ProfileCosmeticCatalog.CosmeticItem item : ProfileCosmeticCatalog.TITLES) {
            boolean isUnlocked = item.isUnlockedBy(unlockedTiers, userLevel);
            boolean isSelected = isUnlocked && item.code().equals(selectedTitle);
            Map<String, Object> dto = mapCosmeticDto(item, isUnlocked, isSelected);
            if (isSelected) resolvedActiveTitle = dto;
            titlesList.add(dto);
        }

        List<Map<String, Object>> bannersList = new ArrayList<>();
        Map<String, Object> resolvedActiveBanner = null;
        for (ProfileCosmeticCatalog.CosmeticItem item : ProfileCosmeticCatalog.BANNER_THEMES) {
            boolean isUnlocked = item.isUnlockedBy(unlockedTiers, userLevel);
            boolean isSelected = isUnlocked && item.code().equals(selectedBannerTheme);
            Map<String, Object> dto = mapCosmeticDto(item, isUnlocked, isSelected);
            if (isSelected) resolvedActiveBanner = dto;
            bannersList.add(dto);
        }

        boolean canFrameColor = userLevel >= ProfileCosmeticCatalog.UNLOCK_LEVEL_FRAME_COLOR
                || unlockedTiers.getOrDefault("loyal_member", 0) >= 2;
        boolean canNickColor = userLevel >= ProfileCosmeticCatalog.UNLOCK_LEVEL_NICK_COLOR
                || unlockedTiers.getOrDefault("comment_master", 0) >= 2;
        boolean canCustomBanner = userLevel >= ProfileCosmeticCatalog.UNLOCK_LEVEL_CUSTOM_BANNER
                || unlockedTiers.getOrDefault("collector", 0) >= 2;
        boolean canNickGlow = userLevel >= ProfileCosmeticCatalog.UNLOCK_LEVEL_NICK_GLOW
                || unlockedTiers.getOrDefault("beloved_member", 0) >= 3
                || unlockedTiers.getOrDefault("collector", 0) >= 3;

        String activeFrameColor = canFrameColor ? ProfileCosmeticCatalog.sanitizeHexColor(selectedFrameColor) : null;
        String activeBannerC1 = canCustomBanner ? ProfileCosmeticCatalog.sanitizeHexColor(selectedBannerColor1) : null;
        String activeBannerC2 = canCustomBanner ? ProfileCosmeticCatalog.sanitizeHexColor(selectedBannerColor2) : null;
        String activeNickColor = canNickColor ? ProfileCosmeticCatalog.sanitizeHexColor(selectedNickColor) : null;
        String activeNickGlow = canNickGlow ? ProfileCosmeticCatalog.sanitizeHexColor(selectedNickGlow) : null;

        Map<String, Object> featureUnlocks = new LinkedHashMap<>();
        featureUnlocks.put("customFrameColor", canFrameColor);
        featureUnlocks.put("customFrameColorLevel", ProfileCosmeticCatalog.UNLOCK_LEVEL_FRAME_COLOR);
        featureUnlocks.put("customFrameColorXp", ProfileCosmeticCatalog.xpForLevel(ProfileCosmeticCatalog.UNLOCK_LEVEL_FRAME_COLOR));
        featureUnlocks.put("customNickColor", canNickColor);
        featureUnlocks.put("customNickColorLevel", ProfileCosmeticCatalog.UNLOCK_LEVEL_NICK_COLOR);
        featureUnlocks.put("customNickColorXp", ProfileCosmeticCatalog.xpForLevel(ProfileCosmeticCatalog.UNLOCK_LEVEL_NICK_COLOR));
        featureUnlocks.put("customBanner", canCustomBanner);
        featureUnlocks.put("customBannerLevel", ProfileCosmeticCatalog.UNLOCK_LEVEL_CUSTOM_BANNER);
        featureUnlocks.put("customBannerXp", ProfileCosmeticCatalog.xpForLevel(ProfileCosmeticCatalog.UNLOCK_LEVEL_CUSTOM_BANNER));
        featureUnlocks.put("customNickGlow", canNickGlow);
        featureUnlocks.put("customNickGlowLevel", ProfileCosmeticCatalog.UNLOCK_LEVEL_NICK_GLOW);
        featureUnlocks.put("customNickGlowXp", ProfileCosmeticCatalog.xpForLevel(ProfileCosmeticCatalog.UNLOCK_LEVEL_NICK_GLOW));

        Map<String, Object> rankMap = new LinkedHashMap<>();
        rankMap.put("xp", rank.xp());
        rankMap.put("level", rank.level());
        rankMap.put("levelName", rank.levelName());
        rankMap.put("currentLevelFloorXp", rank.currentLevelFloorXp());
        rankMap.put("nextLevelXp", rank.nextLevelXp());
        rankMap.put("progressPercent", rank.progressPercent());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("activeFrame", resolvedActiveFrame);
        result.put("activeTitle", resolvedActiveTitle);
        result.put("activeBanner", resolvedActiveBanner);
        result.put("activeBannerTheme", resolvedActiveBanner != null ? resolvedActiveBanner.get("code") : null);
        result.put("frameColor", activeFrameColor);
        result.put("bannerColor1", activeBannerC1);
        result.put("bannerColor2", activeBannerC2);
        result.put("nickColor", activeNickColor);
        result.put("nickGlow", activeNickGlow);
        result.put("frames", framesList);
        result.put("titles", titlesList);
        result.put("banners", bannersList);
        result.put("featureUnlocks", featureUnlocks);
        result.put("rank", rankMap);
        return result;
    }

    public Map<String, Object> updateUserCosmetics(UUID userId, String frameCode, String titleCode) {
        if (userId == null) {
            throw new IllegalArgumentException("Oturum açmanız gerekiyor.");
        }
        evaluateUserBadges(userId);
        Map<String, Integer> unlockedTiers = loadUnlockedTiers(userId);
        int userLevel = ProfileCosmeticCatalog.computeRankInfo(ProfileCosmeticCatalog.computeTotalXp(unlockedTiers)).level();

        String cleanFrame = (frameCode == null || frameCode.isBlank()) ? null : frameCode.trim();
        String cleanTitle = (titleCode == null || titleCode.isBlank()) ? null : titleCode.trim();

        validateCosmeticSelection(cleanFrame, ProfileCosmeticCatalog.FRAME_BY_CODE, unlockedTiers, userLevel, "Geçersiz avatar çerçevesi.", "Bu çerçeve için önce ");
        validateCosmeticSelection(cleanTitle, ProfileCosmeticCatalog.TITLE_BY_CODE, unlockedTiers, userLevel, "Geçersiz özel unvan.", "Bu unvan için önce ");

        personRepository.updateCosmetics(userId, cleanFrame, cleanTitle);
        return getCosmeticsForUser(userId, cleanFrame, cleanTitle);
    }

    public Map<String, Object> updateUserCosmetics(UUID userId,
                                                   String frameCode,
                                                   String titleCode,
                                                   String frameColor,
                                                   String bannerTheme,
                                                   String bannerColor1,
                                                   String bannerColor2,
                                                   String nickColor,
                                                   String nickGlow) {
        if (userId == null) {
            throw new IllegalArgumentException("Oturum açmanız gerekiyor.");
        }
        evaluateUserBadges(userId);
        Map<String, Integer> unlockedTiers = loadUnlockedTiers(userId);
        int userLevel = ProfileCosmeticCatalog.computeRankInfo(ProfileCosmeticCatalog.computeTotalXp(unlockedTiers)).level();

        String cleanFrame = (frameCode == null || frameCode.isBlank()) ? null : frameCode.trim();
        String cleanTitle = (titleCode == null || titleCode.isBlank()) ? null : titleCode.trim();
        String cleanBanner = (bannerTheme == null || bannerTheme.isBlank()) ? null : bannerTheme.trim();

        validateCosmeticSelection(cleanFrame, ProfileCosmeticCatalog.FRAME_BY_CODE, unlockedTiers, userLevel, "Geçersiz avatar çerçevesi.", "Bu çerçeve için önce ");
        validateCosmeticSelection(cleanTitle, ProfileCosmeticCatalog.TITLE_BY_CODE, unlockedTiers, userLevel, "Geçersiz özel unvan.", "Bu unvan için önce ");
        validateCosmeticSelection(cleanBanner, ProfileCosmeticCatalog.BANNER_BY_CODE, unlockedTiers, userLevel, "Geçersiz profil arka plan teması.", "Bu arka plan için önce ");

        String cleanFrameColor = ProfileCosmeticCatalog.sanitizeHexColor(frameColor);
        String cleanBannerC1 = ProfileCosmeticCatalog.sanitizeHexColor(bannerColor1);
        String cleanBannerC2 = ProfileCosmeticCatalog.sanitizeHexColor(bannerColor2);
        String cleanNickColor = ProfileCosmeticCatalog.sanitizeHexColor(nickColor);
        String cleanNickGlow = ProfileCosmeticCatalog.sanitizeHexColor(nickGlow);

        boolean canFrameColor = userLevel >= ProfileCosmeticCatalog.UNLOCK_LEVEL_FRAME_COLOR
                || unlockedTiers.getOrDefault("loyal_member", 0) >= 2;
        boolean canNickColor = userLevel >= ProfileCosmeticCatalog.UNLOCK_LEVEL_NICK_COLOR
                || unlockedTiers.getOrDefault("comment_master", 0) >= 2;
        boolean canCustomBanner = userLevel >= ProfileCosmeticCatalog.UNLOCK_LEVEL_CUSTOM_BANNER
                || unlockedTiers.getOrDefault("collector", 0) >= 2;
        boolean canNickGlow = userLevel >= ProfileCosmeticCatalog.UNLOCK_LEVEL_NICK_GLOW
                || unlockedTiers.getOrDefault("beloved_member", 0) >= 3
                || unlockedTiers.getOrDefault("collector", 0) >= 3;

        if (cleanFrameColor != null && !canFrameColor) {
            throw new IllegalStateException("Özel çerçeve rengi Seviye 5 (360 XP) veya Sadık Üye Sv.2 ile açılır.");
        }
        if ((cleanBannerC1 != null || cleanBannerC2 != null) && !canCustomBanner) {
            throw new IllegalStateException("Özel arka plan gradyanı Seviye 8 (1.050 XP) veya Koleksiyoncu Sv.2 ile açılır.");
        }
        if (cleanNickColor != null && !canNickColor) {
            throw new IllegalStateException("Özel nick rengi Seviye 6 (540 XP) veya Yorum Ustası Sv.2 ile açılır.");
        }
        if (cleanNickGlow != null && !canNickGlow) {
            throw new IllegalStateException("Nick parıltısı Seviye 9 (1.400 XP) veya Sevilen Üye Sv.3 / Koleksiyoncu Sv.3 ile açılır.");
        }

        personRepository.updateCosmetics(userId, cleanFrame, cleanTitle, cleanFrameColor,
                cleanBanner, cleanBannerC1, cleanBannerC2, cleanNickColor, cleanNickGlow);
        return getCosmeticsForUser(userId, cleanFrame, cleanTitle, cleanFrameColor,
                cleanBanner, cleanBannerC1, cleanBannerC2, cleanNickColor, cleanNickGlow);
    }

    private void validateCosmeticSelection(String code,
                                           Map<String, ProfileCosmeticCatalog.CosmeticItem> catalog,
                                           Map<String, Integer> unlockedTiers,
                                           int userLevel,
                                           String invalidMsg,
                                           String prefixMsg) {
        if (code == null) return;
        ProfileCosmeticCatalog.CosmeticItem item = catalog.get(code);
        if (item == null) {
            throw new IllegalArgumentException(invalidMsg);
        }
        if (!item.isUnlockedBy(unlockedTiers, userLevel)) {
            throw new IllegalStateException(prefixMsg + item.requirementLabel().replace(" gerekir", "") + ".");
        }
    }

    private Map<String, Object> mapCosmeticDto(ProfileCosmeticCatalog.CosmeticItem item, boolean unlocked, boolean selected) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("code", item.code());
        map.put("name", item.name());
        map.put("requirementLabel", item.requirementLabel());
        map.put("colorHex", item.colorHex());
        map.put("unlocked", unlocked);
        map.put("selected", selected);
        return map;
    }

    public Map<String, Integer> computeProgressMap(UUID userId) {
        Map<String, Integer> p = new HashMap<>();
        String uid = userId.toString();

        Optional<Person> personOpt = personRepository.findById(userId);
        p.put("first_step", personOpt.isPresent() ? 1 : 0);

        int membershipDays = 0;
        if (personOpt.isPresent() && personOpt.get().getCreatedAt() != null) {
            membershipDays = (int) Math.max(0, ChronoUnit.DAYS.between(personOpt.get().getCreatedAt(), Instant.now()));
        }
        p.put("veteran_member", membershipDays);

        int activeDays = queryInt("SELECT COUNT(*) FROM BLDizi_UserDailyActivity WHERE UserId = ?", uid);
        int nightDays = queryInt("SELECT COUNT(*) FROM BLDizi_UserDailyActivity WHERE UserId = ? AND HasNightActivity = 1", uid);
        int maxDailySlots = queryInt("SELECT COALESCE(MAX(VisitSlots), 0) FROM BLDizi_UserDailyActivity WHERE UserId = ?", uid);
        int distinctMonths = queryInt("SELECT COUNT(DISTINCT FORMAT(ActivityDate, 'yyyy-MM')) FROM BLDizi_UserDailyActivity WHERE UserId = ?", uid);

        p.put("loyal_member", activeDays);
        p.put("night_owl", nightDays);
        p.put("im_here", maxDailySlots);
        p.put("like_clockwork", distinctMonths);

        String blCommentCondition = """
                (
                    EXISTS (SELECT 1 FROM Movie m WHERE m.ID = c.ContentId AND (m.MovieType IN ('BL', 'GL') OR m.isBl = 1 OR EXISTS (SELECT 1 FROM MovieCategories mc WHERE mc.MovieID = m.ID AND mc.CategoryID IN (52, 63))))
                    OR EXISTS (SELECT 1 FROM Series s WHERE s.ID = c.ContentId AND (s.SeriesType IN ('BL', 'GL') OR s.isBl = 1 OR EXISTS (SELECT 1 FROM SeriesCategories sc WHERE sc.SeriesID = s.ID AND sc.CategoryID IN (52, 63))))
                    OR EXISTS (SELECT 1 FROM Episode e JOIN Series s_ep ON e.SeriesId = s_ep.ID WHERE e.ID = c.ContentId AND (s_ep.SeriesType IN ('BL', 'GL') OR s_ep.isBl = 1 OR EXISTS (SELECT 1 FROM SeriesCategories sc WHERE sc.SeriesID = s_ep.ID AND sc.CategoryID IN (52, 63))))
                    OR EXISTS (SELECT 1 FROM Upcoming u WHERE u.ID = c.ContentId AND (u.isBl = 1 OR u.Genre IN ('BL', 'GL')))
                )
                """;

        int totalComments = queryInt("SELECT COUNT(*) FROM Comments c WHERE c.UserId = ? AND " + blCommentCondition, uid);
        int totalLikesReceived = queryInt("SELECT COALESCE(SUM(c.LikeCount), 0) FROM Comments c WHERE c.UserId = ? AND " + blCommentCondition, uid);
        int spoilerComments = queryInt("SELECT COUNT(*) FROM Comments c WHERE c.UserId = ? AND c.Spoiler = 1 AND " + blCommentCondition, uid);
        int maxCommentsSameDayDistinctContent = queryInt("""
                SELECT COALESCE(MAX(cnt), 0) FROM (
                    SELECT COUNT(DISTINCT c.ContentId) AS cnt
                    FROM Comments c
                    WHERE c.UserId = ? AND %s
                    GROUP BY CAST(c.CreatedAt AS DATE)
                ) T
                """.formatted(blCommentCondition), uid);
        int likedCommentsCount = queryInt("""
                SELECT COUNT(DISTINCT cl.CommentId)
                FROM CommentLikes cl
                JOIN Comments c ON cl.CommentId = c.ID
                WHERE cl.UserId = ? AND %s
                """.formatted(blCommentCondition), uid);

        p.put("comment_master", totalComments);
        p.put("beloved_member", totalLikesReceived);
        p.put("spoiler_hunter", spoilerComments);
        p.put("fast_fingers", maxCommentsSameDayDistinctContent);
        p.put("keyboard_monster", likedCommentsCount);

        int repliesReceived = queryInt("""
                SELECT COUNT(DISTINCT reply.ID)
                FROM Comments reply
                JOIN Comments c ON reply.ParentId = c.ID
                WHERE c.UserId = ? AND reply.UserId IS NOT NULL AND reply.UserId != ? AND %s
                """.formatted(blCommentCondition), uid, uid);
        p.put("discussion_starter", repliesReceived);

        int distinctContentVisits = queryInt("SELECT COUNT(DISTINCT ContentId) FROM BLDizi_UserContentVisit WHERE UserId = ?", uid);
        int maxSameContentVisits = queryInt("SELECT COALESCE(MAX(VisitCount), 0) FROM BLDizi_UserContentVisit WHERE UserId = ?", uid);
        int distinctWatchedOrVisited = queryInt("""
                SELECT COUNT(DISTINCT ContentId) FROM (
                    SELECT ContentId FROM BLDizi_UserContentVisit WHERE UserId = ?
                    UNION
                    SELECT ContentId FROM BLDizi_UserWatchHistory WHERE UserID = ?
                ) X
                """, uid, uid);

        p.put("curious_eyes", maxSameContentVisits);
        p.put("content_explorer", distinctWatchedOrVisited);

        p.put("silent_follower", (totalComments == 0 && distinctWatchedOrVisited > 0) ? activeDays : 0);
        p.put("mysterious_member", computeMaxDailyExplorationStreak(userId));

        int favoriteItems = queryInt("""
                SELECT COUNT(DISTINCT I.VideoID)
                FROM BLDizi_UserListItems I
                JOIN BLDizi_UserLists L ON I.ListID = L.ID
                WHERE L.UserID = ?
                """, uid);
        int listsCount = queryInt("SELECT COUNT(*) FROM BLDizi_UserLists WHERE UserID = ?", uid);
        p.put("heart_hunter", favoriteItems);
        p.put("list_architect", listsCount);

        int episodesWatched = queryInt("SELECT COUNT(*) FROM BLDizi_UserWatchHistory WHERE UserID = ? AND ContentType = 'episode'", uid);
        int moviesWatched = queryInt("SELECT COUNT(DISTINCT ContentId) FROM BLDizi_UserWatchHistory WHERE UserID = ? AND ContentType = 'movie'", uid);
        int weekendWatched = queryInt("""
                SELECT COUNT(*) FROM BLDizi_UserWatchHistory
                WHERE UserID = ? AND ((DATEPART(WEEKDAY, WatchedAt) + @@DATEFIRST - 1) %% 7) IN (0, 6)
                """, uid);
        int earlyBirdWatched = queryInt("""
                SELECT COUNT(*) FROM BLDizi_UserWatchHistory
                WHERE UserID = ? AND DATEPART(HOUR, DATEADD(HOUR, 3, WatchedAt)) BETWEEN 6 AND 8
                """, uid);
        int maxEpisodesOneDay = queryInt("""
                SELECT COALESCE(MAX(cnt), 0) FROM (
                    SELECT COUNT(*) AS cnt
                    FROM BLDizi_UserWatchHistory
                    WHERE UserID = ? AND ContentType = 'episode'
                    GROUP BY CAST(WatchedAt AS DATE)
                ) T
                """, uid);
        int finishedSeriesCount = queryInt("""
                SELECT COUNT(*) FROM (
                    SELECT E.SeriesId
                    FROM BLDizi_UserWatchHistory H
                    JOIN Episode E ON H.ContentId = E.ID AND H.ContentType = 'episode'
                    JOIN Series S_fin ON E.SeriesId = S_fin.ID
                    WHERE H.UserID = ?
                      AND (S_fin.SeriesType IN ('BL', 'GL') OR S_fin.isBl = 1 OR EXISTS (SELECT 1 FROM SeriesCategories SC_fin WHERE SC_fin.SeriesID = S_fin.ID AND SC_fin.CategoryID IN (52, 63)))
                    GROUP BY E.SeriesId
                    HAVING COUNT(DISTINCT E.ID) >= (SELECT COUNT(*) FROM Episode E2 WHERE E2.SeriesId = E.SeriesId)
                       AND (SELECT COUNT(*) FROM Episode E2 WHERE E2.SeriesId = E.SeriesId) > 0
                ) F
                """, uid);
        int distinctCategoriesWatched = queryInt("""
                SELECT COUNT(DISTINCT CatId) FROM (
                    SELECT MC.CategoryID AS CatId
                    FROM BLDizi_UserWatchHistory H
                    JOIN MovieCategories MC ON H.ContentId = MC.MovieID
                    WHERE H.UserID = ? AND H.ContentType = 'movie'
                    UNION
                    SELECT SC.CategoryID AS CatId
                    FROM BLDizi_UserWatchHistory H
                    JOIN Episode E ON H.ContentId = E.ID AND H.ContentType = 'episode'
                    JOIN SeriesCategories SC ON E.SeriesId = SC.SeriesID
                    WHERE H.UserID = ?
                ) C
                """, uid, uid);
        int completedStatusCount = queryInt("SELECT COUNT(*) FROM BLDizi_UserWatchStatus WHERE UserId = ? AND Status = 'COMPLETED'", uid);
        int droppedSeriesCount = queryInt("""
                SELECT COUNT(*) FROM (
                    SELECT E.SeriesId
                    FROM BLDizi_UserWatchHistory H
                    JOIN Episode E ON H.ContentId = E.ID AND H.ContentType = 'episode'
                    WHERE H.UserID = ?
                    GROUP BY E.SeriesId
                    HAVING COUNT(DISTINCT E.ID) < (SELECT COUNT(*) FROM Episode E2 WHERE E2.SeriesId = E.SeriesId)
                       AND DATEDIFF(DAY, MAX(H.WatchedAt), GETDATE()) >= 7
                ) D
                """, uid);

        p.put("episode_hunter", episodesWatched);
        p.put("movie_buff", moviesWatched);
        p.put("weekend_warrior", weekendWatched);
        p.put("early_bird", earlyBirdWatched);
        p.put("marathoner", maxEpisodesOneDay);
        p.put("series_finisher", finishedSeriesCount);
        p.put("category_nomad", distinctCategoriesWatched);
        p.put("status_keeper", completedStatusCount);
        p.put("dropper", droppedSeriesCount);

        int socialInteractions = queryInt("""
                SELECT COUNT(DISTINCT OtherUser) FROM (
                    SELECT ReceiverID AS OtherUser FROM UserMessages WHERE SenderID = ?
                    UNION
                    SELECT SenderID AS OtherUser FROM UserMessages WHERE ReceiverID = ?
                    UNION
                    SELECT parent.UserId AS OtherUser
                    FROM Comments reply
                    JOIN Comments parent ON reply.ParentId = parent.ID
                    WHERE reply.UserId = ? AND parent.UserId IS NOT NULL
                      AND EXISTS (SELECT 1 FROM Comments c WHERE c.ID = reply.ID AND %s)
                    UNION
                    SELECT c.UserId AS OtherUser
                    FROM CommentLikes cl
                    JOIN Comments c ON cl.CommentId = c.ID
                    WHERE cl.UserId = ? AND c.UserId IS NOT NULL AND %s
                ) S
                WHERE OtherUser != ?
                """.formatted(blCommentCondition, blCommentCondition), uid, uid, uid, uid, uid);
        p.put("social_butterfly", socialInteractions);

        int requestsCount = queryInt("SELECT COUNT(*) FROM ContentRequest WHERE UserId = ? AND (IsBl = 1 OR LOWER(COALESCE(Platform, '')) = 'bldizi')", uid);
        int ratedSeriesCount = queryInt("SELECT COUNT(DISTINCT SeriesId) FROM BLDizi_SeriesRating WHERE UserId = ?", uid);
        p.put("request_hunter", requestsCount);
        p.put("reviewer", ratedSeriesCount);

        p.put("first_discovery", Math.max(
                badgeRepository.hasEvent(userId, "FIRST_DISCOVERY") ? 1 : 0,
                badgeRepository.countEventsByPrefix(userId, "FIRST_DISCOVERY")));
        p.put("one_more_episode", Math.max(
                badgeRepository.hasEvent(userId, "ONE_MORE_EPISODE") ? 1 : 0,
                badgeRepository.countEventsByPrefix(userId, "ONE_MORE_EPISODE")));
        p.put("secret_door", badgeRepository.hasEvent(userId, "SECRET_DOOR") ? 1 : 0);
        p.put("cipher_solver", badgeRepository.hasEvent(userId, "CIPHER_SOLVER") ? 1 : 0);
        p.put("boomerang", badgeRepository.hasEvent(userId, "BOOMERANG") ? 1 : 0);
        p.put("anniversary_spark", badgeRepository.hasEvent(userId, "ANNIVERSARY_SPARK") ? 1 : 0);
        p.put("treasure_hunter", badgeRepository.countEventsByPrefix(userId, "TREASURE_TASK_")
                + (personOpt.isPresent() && personOpt.get().getBio() != null && !personOpt.get().getBio().isBlank() ? 1 : 0));
        p.put("lucky_star", badgeRepository.hasEvent(userId, "LUCKY_STAR") ? 1 : 0);
        p.put("founders_favorite", badgeRepository.hasEvent(userId, "FOUNDERS_FAVORITE") ? 1 : 0);

        boolean hasJan1 = badgeRepository.hasEvent(userId, "NEW_YEAR_FIRST")
                || queryInt("SELECT COUNT(*) FROM BLDizi_UserDailyActivity WHERE UserId = ? AND MONTH(ActivityDate) = 1 AND DAY(ActivityDate) = 1", uid) > 0;
        boolean hasDec31 = badgeRepository.hasEvent(userId, "YEAR_END_GUEST")
                || queryInt("SELECT COUNT(*) FROM BLDizi_UserDailyActivity WHERE UserId = ? AND MONTH(ActivityDate) = 12 AND DAY(ActivityDate) = 31", uid) > 0;
        p.put("new_year_first", hasJan1 ? 1 : 0);
        p.put("year_end_guest", hasDec31 ? 1 : 0);

        return p;
    }

    private int computeMaxDailyExplorationStreak(UUID userId) {
        try {
            List<LocalDate> dates = jdbcTemplate.query("""
                    SELECT DISTINCT CAST(FirstVisitedAt AS DATE) AS VisitDate
                    FROM BLDizi_UserContentVisit
                    WHERE UserId = ?
                    ORDER BY VisitDate ASC
                    """, (rs, rowNum) -> rs.getDate("VisitDate").toLocalDate(), userId.toString());

            if (dates.isEmpty()) return 0;
            int maxStreak = 1;
            int current = 1;
            for (int i = 1; i < dates.size(); i++) {
                if (dates.get(i - 1).plusDays(1).equals(dates.get(i))) {
                    current++;
                    maxStreak = Math.max(maxStreak, current);
                } else if (!dates.get(i - 1).equals(dates.get(i))) {
                    current = 1;
                }
            }
            return maxStreak;
        } catch (Exception e) {
            return 0;
        }
    }

    private int queryInt(String sql, Object... args) {
        try {
            Integer val = jdbcTemplate.queryForObject(sql, Integer.class, args);
            return val != null ? val : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    private boolean isMetaBadge(String code) {
        return "collector".equals(code) || "badge_master".equals(code) || "perfect_collection".equals(code);
    }
}
