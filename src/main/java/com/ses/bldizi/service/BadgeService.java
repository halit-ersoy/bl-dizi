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
                badgeRepository.recordUniqueEvent(userId, "ONE_MORE_EPISODE", contentId.toString());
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

    public List<String> evaluateUserBadges(UUID userId) {
        if (userId == null) return Collections.emptyList();
        badgeRepository.ensureSchema();

        Map<String, Integer> progress = computeProgressMap(userId);
        Set<String> unlocked = badgeRepository.getUnlockedBadgeCodes(userId);
        Set<String> revoked = badgeRepository.getRevokedBadgeCodes(userId);
        List<String> newlyUnlocked = new ArrayList<>();

        for (BadgeDefinition def : BadgeCatalog.ALL_BADGES) {
            if (isMetaBadge(def.code())) continue;
            if (revoked.contains(def.code())) continue;
            int current = progress.getOrDefault(def.code(), 0);
            if (current >= def.targetValue() && !unlocked.contains(def.code())) {
                if (badgeRepository.unlockBadge(userId, def.code())) {
                    unlocked.add(def.code());
                    newlyUnlocked.add(def.code());
                }
            }
        }

        int totalUnlockedCount = unlocked.size();
        if (totalUnlockedCount >= 20 && !unlocked.contains("collector") && !revoked.contains("collector")) {
            if (badgeRepository.unlockBadge(userId, "collector")) {
                unlocked.add("collector");
                newlyUnlocked.add("collector");
                totalUnlockedCount++;
            }
        }
        if (totalUnlockedCount >= 50 && !unlocked.contains("badge_master") && !revoked.contains("badge_master")) {
            if (badgeRepository.unlockBadge(userId, "badge_master")) {
                unlocked.add("badge_master");
                newlyUnlocked.add("badge_master");
            }
        }

        boolean allCommonUnlocked = BadgeCatalog.ALL_BADGES.stream()
                .filter(b -> !b.special() && !"perfect_collection".equals(b.code()))
                .allMatch(b -> unlocked.contains(b.code()));
        if (allCommonUnlocked && !unlocked.contains("perfect_collection") && !revoked.contains("perfect_collection")) {
            if (badgeRepository.unlockBadge(userId, "perfect_collection")) {
                unlocked.add("perfect_collection");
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
        for (Map<String, Object> r : unlockedRows) {
            unlockedByCode.put(String.valueOf(r.get("BadgeCode")), r);
        }

        int unlockedCount = unlockedByCode.size();
        progress.put("collector", unlockedCount);
        progress.put("badge_master", unlockedCount);

        long commonTotal = BadgeCatalog.ALL_BADGES.stream()
                .filter(b -> !b.special() && !"perfect_collection".equals(b.code()))
                .count();
        long commonUnlocked = BadgeCatalog.ALL_BADGES.stream()
                .filter(b -> !b.special() && !"perfect_collection".equals(b.code()))
                .filter(b -> unlockedByCode.containsKey(b.code()))
                .count();
        progress.put("perfect_collection", unlockedByCode.containsKey("perfect_collection") ? 1 : (int) ((commonUnlocked * 100) / Math.max(1, commonTotal)));

        List<Map<String, Object>> items = new ArrayList<>();
        List<Map<String, Object>> showcased = new ArrayList<>();

        for (BadgeDefinition def : BadgeCatalog.ALL_BADGES) {
            Map<String, Object> row = unlockedByCode.get(def.code());
            boolean isUnlocked = row != null;
            boolean isShowcased = isUnlocked && (Boolean.TRUE.equals(row.get("IsShowcased"))
                    || (row.get("IsShowcased") instanceof Number n && n.intValue() == 1));

            int target = "perfect_collection".equals(def.code()) && !isUnlocked ? 100 : def.targetValue();
            int current = Math.min(target, progress.getOrDefault(def.code(), isUnlocked ? target : 0));
            if (isUnlocked) current = target;
            int pct = target > 0 ? Math.min(100, Math.round((current * 100.0f) / target)) : (isUnlocked ? 100 : 0);

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("code", def.code());
            item.put("name", def.name());
            item.put("description", (def.secret() && !isUnlocked)
                    ? "Gizli başarım — siteyi keşfederek açabilirsiniz."
                    : def.description());
            item.put("category", def.category());
            item.put("rarity", def.rarity());
            item.put("icon", def.icon());
            item.put("colorHex", def.colorHex());
            item.put("targetValue", target);
            item.put("currentValue", current);
            item.put("progressPercent", pct);
            item.put("unlocked", isUnlocked);
            item.put("showcased", isShowcased);
            item.put("secret", def.secret());
            item.put("special", def.special());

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
        result.put("completionPercent", completionPercent);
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
            Map<String, Object> dto = new LinkedHashMap<>();
            dto.put("code", def.code());
            dto.put("name", def.name());
            dto.put("description", def.description());
            dto.put("rarity", def.rarity());
            dto.put("icon", def.icon());
            dto.put("colorHex", def.colorHex());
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
        Set<String> unlocked = userId != null ? badgeRepository.getUnlockedBadgeCodes(userId) : Collections.emptySet();

        List<Map<String, Object>> framesList = new ArrayList<>();
        String resolvedActiveFrame = null;
        for (ProfileCosmeticCatalog.CosmeticItem item : ProfileCosmeticCatalog.FRAMES) {
            boolean isUnlocked = item.isUnlockedBy(unlocked);
            boolean isSelected = isUnlocked && item.code().equals(selectedFrame);
            if (isSelected) resolvedActiveFrame = item.code();
            framesList.add(mapCosmeticDto(item, isUnlocked, isSelected));
        }

        List<Map<String, Object>> titlesList = new ArrayList<>();
        Map<String, Object> resolvedActiveTitle = null;
        for (ProfileCosmeticCatalog.CosmeticItem item : ProfileCosmeticCatalog.TITLES) {
            boolean isUnlocked = item.isUnlockedBy(unlocked);
            boolean isSelected = isUnlocked && item.code().equals(selectedTitle);
            Map<String, Object> dto = mapCosmeticDto(item, isUnlocked, isSelected);
            if (isSelected) resolvedActiveTitle = dto;
            titlesList.add(dto);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("activeFrame", resolvedActiveFrame);
        result.put("activeTitle", resolvedActiveTitle);
        result.put("frames", framesList);
        result.put("titles", titlesList);
        return result;
    }

    public Map<String, Object> updateUserCosmetics(UUID userId, String frameCode, String titleCode) {
        if (userId == null) {
            throw new IllegalArgumentException("Oturum açmanız gerekiyor.");
        }
        evaluateUserBadges(userId);
        Set<String> unlocked = badgeRepository.getUnlockedBadgeCodes(userId);

        String cleanFrame = (frameCode == null || frameCode.isBlank()) ? null : frameCode.trim();
        String cleanTitle = (titleCode == null || titleCode.isBlank()) ? null : titleCode.trim();

        if (cleanFrame != null) {
            ProfileCosmeticCatalog.CosmeticItem frame = ProfileCosmeticCatalog.FRAME_BY_CODE.get(cleanFrame);
            if (frame == null) {
                throw new IllegalArgumentException("Geçersiz avatar çerçevesi.");
            }
            if (!frame.isUnlockedBy(unlocked)) {
                throw new IllegalStateException("Bu çerçeve için önce " + frame.requirementLabel().replace(" gerekir", "") + ".");
            }
        }

        if (cleanTitle != null) {
            ProfileCosmeticCatalog.CosmeticItem title = ProfileCosmeticCatalog.TITLE_BY_CODE.get(cleanTitle);
            if (title == null) {
                throw new IllegalArgumentException("Geçersiz özel unvan.");
            }
            if (!title.isUnlockedBy(unlocked)) {
                throw new IllegalStateException("Bu unvan için önce " + title.requirementLabel().replace(" gerekir", "") + ".");
            }
        }

        personRepository.updateCosmetics(userId, cleanFrame, cleanTitle);
        return getCosmeticsForUser(userId, cleanFrame, cleanTitle);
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
        p.put("legend_contributor", totalComments);
        p.put("beloved_member", totalLikesReceived);
        p.put("spoiler_hunter", spoilerComments);
        p.put("fast_fingers", maxCommentsSameDayDistinctContent);
        p.put("keyboard_monster", likedCommentsCount);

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
        p.put("died_of_curiosity", distinctContentVisits);
        p.put("content_explorer", distinctWatchedOrVisited);

        p.put("silent_follower", (totalComments == 0 && distinctWatchedOrVisited > 0) ? activeDays : 0);
        p.put("mysterious_member", computeMaxDailyExplorationStreak(userId));

        int favoriteItems = queryInt("""
                SELECT COUNT(DISTINCT I.VideoID)
                FROM BLDizi_UserListItems I
                JOIN BLDizi_UserLists L ON I.ListID = L.ID
                WHERE L.UserID = ?
                """, uid);
        p.put("heart_hunter", favoriteItems);
        p.put("too_many_favorites", favoriteItems);

        int episodesWatched = queryInt("SELECT COUNT(*) FROM BLDizi_UserWatchHistory WHERE UserID = ? AND ContentType = 'episode'", uid);
        int maxEpisodesOneDay = queryInt("""
                SELECT COALESCE(MAX(cnt), 0) FROM (
                    SELECT COUNT(*) AS cnt
                    FROM BLDizi_UserWatchHistory
                    WHERE UserID = ? AND ContentType = 'episode'
                    GROUP BY CAST(WatchedAt AS DATE)
                ) T
                """, uid);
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
        p.put("marathoner", maxEpisodesOneDay);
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

        p.put("first_discovery", badgeRepository.hasEvent(userId, "FIRST_DISCOVERY") ? 1 : 0);
        p.put("one_more_episode", badgeRepository.hasEvent(userId, "ONE_MORE_EPISODE") ? 1 : 0);
        p.put("secret_door", badgeRepository.hasEvent(userId, "SECRET_DOOR") ? 1 : 0);
        p.put("cipher_solver", badgeRepository.hasEvent(userId, "CIPHER_SOLVER") ? 1 : 0);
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
