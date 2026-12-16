package com.ses.bldizi.repository;

import com.ses.bldizi.model.BadgeDefinition;
import com.ses.bldizi.service.BadgeCatalog;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.time.LocalDate;
import java.util.*;

@Repository
@SuppressWarnings({"SqlResolve", "SqlNoDataSourceInspection"})
public class BadgeRepository {

    public static final String BL_MOVIE_PREDICATE =
            "(M.MovieType IN ('BL', 'GL') OR M.isBl = 1 OR EXISTS (SELECT 1 FROM MovieCategories MC_BL WHERE MC_BL.MovieID = M.ID AND MC_BL.CategoryID IN (52, 63)))";
    public static final String BL_SERIES_PREDICATE =
            "(S.SeriesType IN ('BL', 'GL') OR S.isBl = 1 OR EXISTS (SELECT 1 FROM SeriesCategories SC_BL WHERE SC_BL.SeriesID = S.ID AND SC_BL.CategoryID IN (52, 63)))";

    private final JdbcTemplate jdbcTemplate;
    private static volatile boolean schemaEnsured = false;

    public BadgeRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
        ensureSchema();
    }

    public void ensureSchema() {
        if (schemaEnsured) return;
        synchronized (BadgeRepository.class) {
            if (schemaEnsured) return;
            try {
                jdbcTemplate.execute("""
                        IF NOT EXISTS (SELECT * FROM sysobjects WHERE name='BadgeDefinition' AND xtype='U')
                        BEGIN
                            CREATE TABLE BadgeDefinition (
                                Code NVARCHAR(64) PRIMARY KEY,
                                Name NVARCHAR(100) NOT NULL,
                                Description NVARCHAR(300) NOT NULL,
                                Category NVARCHAR(50) NOT NULL,
                                Rarity NVARCHAR(20) NOT NULL,
                                Icon NVARCHAR(64) NOT NULL,
                                ColorHex NVARCHAR(20) NOT NULL,
                                TargetValue INT NOT NULL DEFAULT 1,
                                IsSecret BIT NOT NULL DEFAULT 0,
                                IsSpecial BIT NOT NULL DEFAULT 0,
                                SortOrder INT NOT NULL DEFAULT 0
                            );
                        END
                        """);

                jdbcTemplate.execute("""
                        IF NOT EXISTS (SELECT * FROM sysobjects WHERE name='BLDizi_UserBadge' AND xtype='U')
                        BEGIN
                            CREATE TABLE BLDizi_UserBadge (
                                ID UNIQUEIDENTIFIER DEFAULT NEWID() PRIMARY KEY,
                                UserId UNIQUEIDENTIFIER NOT NULL,
                                BadgeCode NVARCHAR(64) NOT NULL,
                                UnlockedAt DATETIME2 NOT NULL DEFAULT GETUTCDATE(),
                                Notified BIT NOT NULL DEFAULT 0,
                                IsShowcased BIT NOT NULL DEFAULT 0,
                                CONSTRAINT UQ_BLDizi_UserBadge_User_Code UNIQUE (UserId, BadgeCode),
                                CONSTRAINT FK_BLDizi_UserBadge_Person FOREIGN KEY (UserId) REFERENCES Person(ID) ON DELETE CASCADE
                            );
                            CREATE NONCLUSTERED INDEX IX_BLDizi_UserBadge_User ON BLDizi_UserBadge(UserId, UnlockedAt DESC);
                        END
                        """);

                jdbcTemplate.execute("""
                        IF NOT EXISTS (SELECT * FROM sysobjects WHERE name='BLDizi_UserDailyActivity' AND xtype='U')
                        BEGIN
                            CREATE TABLE BLDizi_UserDailyActivity (
                                UserId UNIQUEIDENTIFIER NOT NULL,
                                ActivityDate DATE NOT NULL,
                                VisitSlots INT NOT NULL DEFAULT 1,
                                LastPingAt DATETIME2 NULL,
                                HasNightActivity BIT NOT NULL DEFAULT 0,
                                CONSTRAINT PK_BLDizi_UserDailyActivity PRIMARY KEY (UserId, ActivityDate),
                                CONSTRAINT FK_BLDizi_UserDailyActivity_Person FOREIGN KEY (UserId) REFERENCES Person(ID) ON DELETE CASCADE
                            );
                        END
                        """);

                jdbcTemplate.execute("""
                        IF NOT EXISTS (SELECT * FROM sysobjects WHERE name='BLDizi_UserContentVisit' AND xtype='U')
                        BEGIN
                            CREATE TABLE BLDizi_UserContentVisit (
                                UserId UNIQUEIDENTIFIER NOT NULL,
                                ContentId UNIQUEIDENTIFIER NOT NULL,
                                ContentType NVARCHAR(20) NOT NULL DEFAULT 'content',
                                VisitCount INT NOT NULL DEFAULT 1,
                                FirstVisitedAt DATETIME2 NOT NULL DEFAULT GETUTCDATE(),
                                LastVisitedAt DATETIME2 NOT NULL DEFAULT GETUTCDATE(),
                                CONSTRAINT PK_BLDizi_UserContentVisit PRIMARY KEY (UserId, ContentId),
                                CONSTRAINT FK_BLDizi_UserContentVisit_Person FOREIGN KEY (UserId) REFERENCES Person(ID) ON DELETE CASCADE
                            );
                            CREATE NONCLUSTERED INDEX IX_BLDizi_UserContentVisit_Content ON BLDizi_UserContentVisit(ContentId);
                        END
                        """);

                jdbcTemplate.execute("""
                        IF NOT EXISTS (SELECT * FROM sysobjects WHERE name='BLDizi_UserBadgeEvent' AND xtype='U')
                        BEGIN
                            CREATE TABLE BLDizi_UserBadgeEvent (
                                ID UNIQUEIDENTIFIER DEFAULT NEWID() PRIMARY KEY,
                                UserId UNIQUEIDENTIFIER NOT NULL,
                                EventKey NVARCHAR(64) NOT NULL,
                                EventData NVARCHAR(255) NULL,
                                CreatedAt DATETIME2 NOT NULL DEFAULT GETUTCDATE(),
                                CONSTRAINT UQ_BLDizi_UserBadgeEvent_User_Key UNIQUE (UserId, EventKey),
                                CONSTRAINT FK_BLDizi_UserBadgeEvent_Person FOREIGN KEY (UserId) REFERENCES Person(ID) ON DELETE CASCADE
                            );
                        END
                        """);

                jdbcTemplate.execute("""
                        IF NOT EXISTS (SELECT * FROM sysobjects WHERE name='BLDizi_SeriesRating' AND xtype='U')
                        BEGIN
                            CREATE TABLE BLDizi_SeriesRating (
                                UserId UNIQUEIDENTIFIER NOT NULL,
                                SeriesId UNIQUEIDENTIFIER NOT NULL,
                                Rating INT NOT NULL,
                                UpdatedAt DATETIME2 NOT NULL DEFAULT GETUTCDATE(),
                                CONSTRAINT PK_BLDizi_SeriesRating PRIMARY KEY (UserId, SeriesId),
                                CONSTRAINT FK_BLDizi_SeriesRating_Person FOREIGN KEY (UserId) REFERENCES Person(ID) ON DELETE CASCADE
                            );
                        END
                        """);

                jdbcTemplate.execute("""
                        IF NOT EXISTS (SELECT * FROM sysobjects WHERE name='UserFollow' AND xtype='U')
                        BEGIN
                            CREATE TABLE UserFollow (
                                FollowerId UNIQUEIDENTIFIER NOT NULL,
                                TargetUserId UNIQUEIDENTIFIER NOT NULL,
                                CreatedAt DATETIME2 NOT NULL DEFAULT GETUTCDATE(),
                                CONSTRAINT PK_UserFollow PRIMARY KEY (FollowerId, TargetUserId),
                                CONSTRAINT FK_UserFollow_Follower FOREIGN KEY (FollowerId) REFERENCES Person(ID),
                                CONSTRAINT FK_UserFollow_Target FOREIGN KEY (TargetUserId) REFERENCES Person(ID)
                            );
                        END
                        """);

                jdbcTemplate.execute("""
                        IF NOT EXISTS (SELECT * FROM sysobjects WHERE name='BLDizi_UserWatchStatus' AND xtype='U')
                        BEGIN
                            CREATE TABLE BLDizi_UserWatchStatus (
                                UserId UNIQUEIDENTIFIER NOT NULL,
                                ContentId UNIQUEIDENTIFIER NOT NULL,
                                ContentType NVARCHAR(20) NOT NULL,
                                Status NVARCHAR(20) NOT NULL,
                                UpdatedAt DATETIME2 NOT NULL DEFAULT GETUTCDATE(),
                                CONSTRAINT PK_BLDizi_UserWatchStatus PRIMARY KEY (UserId, ContentId),
                                CONSTRAINT FK_BLDizi_UserWatchStatus_Person FOREIGN KEY (UserId) REFERENCES Person(ID) ON DELETE CASCADE
                            );
                        END
                        IF NOT EXISTS (SELECT * FROM sys.indexes WHERE name = 'IX_BLDizi_UserWatchStatus_User' AND object_id = OBJECT_ID('BLDizi_UserWatchStatus'))
                        BEGIN
                            CREATE NONCLUSTERED INDEX IX_BLDizi_UserWatchStatus_User ON BLDizi_UserWatchStatus(UserId, Status, UpdatedAt DESC);
                        END
                        """);

                jdbcTemplate.execute("""
                        IF NOT EXISTS (SELECT * FROM sys.columns WHERE object_id = OBJECT_ID('BLDizi_UserBadge') AND name = 'CurrentTier')
                        BEGIN
                            ALTER TABLE BLDizi_UserBadge ADD CurrentTier INT NOT NULL DEFAULT 1;
                        END
                        """);
                jdbcTemplate.execute("""
                        IF NOT EXISTS (SELECT * FROM sys.columns WHERE object_id = OBJECT_ID('BLDizi_UserBadge') AND name = 'NotifiedTier')
                        BEGIN
                            ALTER TABLE BLDizi_UserBadge ADD NotifiedTier INT NOT NULL DEFAULT 0;
                        END
                        """);
                jdbcTemplate.execute("""
                        UPDATE BLDizi_UserBadge SET NotifiedTier = CurrentTier WHERE Notified = 1 AND NotifiedTier = 0;
                        """);
                migrateLegacyMergedBadges();
                syncBadgeDefinitions();
                schemaEnsured = true;
            } catch (Exception e) {
                System.err.println("BLDizi BadgeRepository ensureSchema error: " + e.getMessage());
            }
        }
    }

    private void syncBadgeDefinitions() {
        String upsertSql = """
                IF EXISTS (SELECT 1 FROM BadgeDefinition WHERE Code = ?)
                BEGIN
                    UPDATE BadgeDefinition
                    SET Name = ?, Description = ?, Category = ?, Rarity = ?, Icon = ?, ColorHex = ?, TargetValue = ?, IsSecret = ?, IsSpecial = ?, SortOrder = ?
                    WHERE Code = ?
                END
                ELSE
                BEGIN
                    INSERT INTO BadgeDefinition (Code, Name, Description, Category, Rarity, Icon, ColorHex, TargetValue, IsSecret, IsSpecial, SortOrder)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                END
                """;
        for (BadgeDefinition b : BadgeCatalog.ALL_BADGES) {
            jdbcTemplate.update(upsertSql,
                    b.code(),
                    b.name(), b.description(), b.category(), b.rarity(), b.icon(), b.colorHex(), b.targetValue(), b.secret() ? 1 : 0, b.special() ? 1 : 0, b.sortOrder(),
                    b.code(),
                    b.code(), b.name(), b.description(), b.category(), b.rarity(), b.icon(), b.colorHex(), b.targetValue(), b.secret() ? 1 : 0, b.special() ? 1 : 0, b.sortOrder());
        }
    }

    private void migrateLegacyMergedBadges() {
        for (Map.Entry<String, BadgeCatalog.LegacyMergeTarget> entry : BadgeCatalog.LEGACY_MERGE_MAP.entrySet()) {
            String oldCode = entry.getKey();
            String newCode = entry.getValue().targetCode();
            int minTier = entry.getValue().minTier();
            try {
                jdbcTemplate.update("""
                        UPDATE tgt
                        SET tgt.CurrentTier = CASE WHEN tgt.CurrentTier < ? THEN ? ELSE tgt.CurrentTier END,
                            tgt.IsShowcased = CASE WHEN src.IsShowcased = 1 THEN 1 ELSE tgt.IsShowcased END
                        FROM BLDizi_UserBadge tgt
                        JOIN BLDizi_UserBadge src ON src.UserId = tgt.UserId
                        WHERE tgt.BadgeCode = ? AND src.BadgeCode = ?
                        """, minTier, minTier, newCode, oldCode);
                jdbcTemplate.update("""
                        INSERT INTO BLDizi_UserBadge (UserId, BadgeCode, UnlockedAt, Notified, IsShowcased, CurrentTier, NotifiedTier)
                        SELECT UserId, ?, UnlockedAt, Notified, IsShowcased, ?, CASE WHEN Notified = 1 THEN ? ELSE 0 END
                        FROM BLDizi_UserBadge src
                        WHERE src.BadgeCode = ?
                          AND NOT EXISTS (SELECT 1 FROM BLDizi_UserBadge ex WHERE ex.UserId = src.UserId AND ex.BadgeCode = ?)
                        """, newCode, minTier, minTier, oldCode, newCode);
                jdbcTemplate.update("DELETE FROM BLDizi_UserBadge WHERE BadgeCode = ?", oldCode);
                jdbcTemplate.update("DELETE FROM BLDizi_UserBadgeEvent WHERE EventKey = ?", "REVOKED_" + oldCode);
            } catch (Exception ignored) {}
        }
    }

    public LocalDate getLatestActivityDate(UUID userId) {
        ensureSchema();
        try {
            Date d = jdbcTemplate.queryForObject(
                    "SELECT MAX(ActivityDate) FROM BLDizi_UserDailyActivity WHERE UserId = ?",
                    Date.class, userId.toString());
            return d != null ? d.toLocalDate() : null;
        } catch (Exception e) {
            return null;
        }
    }

    public void recordDailyPing(UUID userId, LocalDate activityDate, boolean isNightHour) {
        ensureSchema();
        String sql = """
                IF EXISTS (SELECT 1 FROM BLDizi_UserDailyActivity WHERE UserId = ? AND ActivityDate = ?)
                BEGIN
                    UPDATE BLDizi_UserDailyActivity
                    SET VisitSlots = CASE
                            WHEN LastPingAt IS NULL OR DATEDIFF(MINUTE, LastPingAt, GETUTCDATE()) >= 10
                            THEN VisitSlots + 1
                            ELSE VisitSlots
                        END,
                        LastPingAt = CASE
                            WHEN LastPingAt IS NULL OR DATEDIFF(MINUTE, LastPingAt, GETUTCDATE()) >= 10
                            THEN GETUTCDATE()
                            ELSE LastPingAt
                        END,
                        HasNightActivity = CASE WHEN HasNightActivity = 1 OR ? = 1 THEN 1 ELSE 0 END
                    WHERE UserId = ? AND ActivityDate = ?
                END
                ELSE
                BEGIN
                    INSERT INTO BLDizi_UserDailyActivity (UserId, ActivityDate, VisitSlots, LastPingAt, HasNightActivity)
                    VALUES (?, ?, 1, GETUTCDATE(), ?)
                END
                """;
        Date sqlDate = Date.valueOf(activityDate);
        int nightBit = isNightHour ? 1 : 0;
        jdbcTemplate.update(sql, userId.toString(), sqlDate, nightBit, userId.toString(), sqlDate,
                userId.toString(), sqlDate, nightBit);
    }

    public boolean recordContentVisit(UUID userId, UUID contentId, String contentType) {
        ensureSchema();
        String type = (contentType == null || contentType.isBlank()) ? "content" : contentType.trim().toLowerCase(Locale.ROOT);
        String sql = """
                IF EXISTS (SELECT 1 FROM BLDizi_UserContentVisit WHERE UserId = ? AND ContentId = ?)
                BEGIN
                    UPDATE BLDizi_UserContentVisit
                    SET VisitCount = VisitCount + 1, LastVisitedAt = GETUTCDATE(), ContentType = ?
                    WHERE UserId = ? AND ContentId = ?
                END
                ELSE
                BEGIN
                    INSERT INTO BLDizi_UserContentVisit (UserId, ContentId, ContentType, VisitCount, FirstVisitedAt, LastVisitedAt)
                    VALUES (?, ?, ?, 1, GETUTCDATE(), GETUTCDATE())
                END
                """;
        jdbcTemplate.update(sql, userId.toString(), contentId.toString(), type, userId.toString(), contentId.toString(),
                userId.toString(), contentId.toString(), type);

        try {
            Integer visitorsCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM BLDizi_UserContentVisit WHERE ContentId = ?",
                    Integer.class, contentId.toString());
            if (visitorsCount != null && visitorsCount == 1) {
                return recordUniqueEvent(userId, "FIRST_DISCOVERY_" + contentId, contentId.toString());
            }
        } catch (Exception ignored) {}
        return false;
    }

    public boolean recordUniqueEvent(UUID userId, String eventKey, String eventData) {
        ensureSchema();
        try {
            Integer exists = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM BLDizi_UserBadgeEvent WHERE UserId = ? AND EventKey = ?",
                    Integer.class, userId.toString(), eventKey);
            if (exists != null && exists > 0) {
                return false;
            }
            jdbcTemplate.update(
                    "INSERT INTO BLDizi_UserBadgeEvent (UserId, EventKey, EventData) VALUES (?, ?, ?)",
                    userId.toString(), eventKey, eventData);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public boolean hasEvent(UUID userId, String eventKey) {
        ensureSchema();
        try {
            Integer count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM BLDizi_UserBadgeEvent WHERE UserId = ? AND EventKey = ?",
                    Integer.class, userId.toString(), eventKey);
            return count != null && count > 0;
        } catch (Exception e) {
            return false;
        }
    }

    public int countEventsByPrefix(UUID userId, String prefix) {
        ensureSchema();
        try {
            Integer count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM BLDizi_UserBadgeEvent WHERE UserId = ? AND EventKey LIKE ?",
                    Integer.class, userId.toString(), prefix + "%");
            return count != null ? count : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    public Map<String, Integer> getUnlockedBadgeTiers(UUID userId) {
        ensureSchema();
        Map<String, Integer> tiers = new HashMap<>();
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT BadgeCode, COALESCE(CurrentTier, 1) AS CurrentTier FROM BLDizi_UserBadge WHERE UserId = ?",
                    userId.toString());
            for (Map<String, Object> r : rows) {
                String code = String.valueOf(r.get("BadgeCode"));
                int tier = r.get("CurrentTier") instanceof Number n ? Math.max(1, n.intValue()) : 1;
                tiers.put(code, tier);
            }
        } catch (Exception ignored) {}
        return tiers;
    }

    public Set<String> getUnlockedBadgeCodes(UUID userId) {
        return new HashSet<>(getUnlockedBadgeTiers(userId).keySet());
    }

    public boolean unlockBadge(UUID userId, String badgeCode) {
        return unlockBadgeTier(userId, badgeCode, 1);
    }

    public boolean unlockBadgeTier(UUID userId, String badgeCode, int targetTier) {
        ensureSchema();
        int clampedTier = Math.max(1, Math.min(3, targetTier));
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT COALESCE(CurrentTier, 1) AS CurrentTier FROM BLDizi_UserBadge WHERE UserId = ? AND BadgeCode = ?",
                    userId.toString(), badgeCode);
            if (rows.isEmpty()) {
                jdbcTemplate.update(
                        "INSERT INTO BLDizi_UserBadge (UserId, BadgeCode, UnlockedAt, Notified, IsShowcased, CurrentTier, NotifiedTier) VALUES (?, ?, GETUTCDATE(), 0, 0, ?, 0)",
                        userId.toString(), badgeCode, clampedTier);
                return true;
            }
            int currentTier = rows.get(0).get("CurrentTier") instanceof Number n ? n.intValue() : 1;
            if (clampedTier > currentTier) {
                jdbcTemplate.update(
                        "UPDATE BLDizi_UserBadge SET CurrentTier = ?, Notified = 0, UnlockedAt = GETUTCDATE() WHERE UserId = ? AND BadgeCode = ?",
                        clampedTier, userId.toString(), badgeCode);
                return true;
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    public List<Map<String, Object>> getUserBadgesRaw(UUID userId) {
        ensureSchema();
        return jdbcTemplate.queryForList(
                "SELECT BadgeCode, UnlockedAt, Notified, IsShowcased, COALESCE(CurrentTier, 1) AS CurrentTier, COALESCE(NotifiedTier, 0) AS NotifiedTier FROM BLDizi_UserBadge WHERE UserId = ? ORDER BY UnlockedAt DESC",
                userId.toString());
    }

    public List<Map<String, Object>> getUnnotifiedBadges(UUID userId) {
        ensureSchema();
        return jdbcTemplate.queryForList(
                "SELECT BadgeCode, UnlockedAt, COALESCE(CurrentTier, 1) AS CurrentTier, COALESCE(NotifiedTier, 0) AS NotifiedTier FROM BLDizi_UserBadge WHERE UserId = ? AND (Notified = 0 OR COALESCE(NotifiedTier, 0) < COALESCE(CurrentTier, 1)) ORDER BY UnlockedAt ASC",
                userId.toString());
    }

    public Map<UUID, List<Map<String, Object>>> getShowcaseBadgesForUsers(Collection<UUID> userIds, int limitPerUser) {
        ensureSchema();
        Map<UUID, List<Map<String, Object>>> result = new HashMap<>();
        if (userIds == null || userIds.isEmpty() || limitPerUser <= 0) {
            return result;
        }

        List<UUID> uniqueIds = userIds.stream().filter(Objects::nonNull).distinct().toList();
        if (uniqueIds.isEmpty()) {
            return result;
        }

        String placeholders = String.join(",", Collections.nCopies(uniqueIds.size(), "?"));
        String sql = "SELECT UserId, BadgeCode, IsShowcased, UnlockedAt, COALESCE(CurrentTier, 1) AS CurrentTier FROM BLDizi_UserBadge WHERE UserId IN (" + placeholders + ") AND IsShowcased = 1";
        Object[] params = uniqueIds.stream().map(UUID::toString).toArray();

        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, params);
            Map<UUID, List<Map<String, Object>>> grouped = new HashMap<>();
            for (Map<String, Object> row : rows) {
                Object uidObj = row.get("UserId");
                if (uidObj == null) continue;
                UUID uid = UUID.fromString(uidObj.toString());
                String code = String.valueOf(row.get("BadgeCode"));
                BadgeDefinition def = BadgeCatalog.BY_CODE.get(code);
                if (def == null) continue;

                int tier = row.get("CurrentTier") instanceof Number n ? Math.max(1, n.intValue()) : 1;
                BadgeDefinition.TierSpec spec = def.specForTier(tier);
                boolean showcased = Boolean.TRUE.equals(row.get("IsShowcased"))
                        || (row.get("IsShowcased") instanceof Number n && n.intValue() == 1);

                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("code", def.code());
                entry.put("name", def.isTiered() ? def.name() + " (Sv." + tier + ")" : def.name());
                entry.put("icon", def.icon());
                entry.put("colorHex", spec.colorHex());
                entry.put("rarity", def.rarity());
                entry.put("tier", tier);
                entry.put("tiered", def.isTiered());
                entry.put("_showcased", showcased);
                entry.put("_weight", rarityWeight(def.rarity()) * 10 + tier);

                grouped.computeIfAbsent(uid, k -> new ArrayList<>()).add(entry);
            }

            for (Map.Entry<UUID, List<Map<String, Object>>> e : grouped.entrySet()) {
                List<Map<String, Object>> sorted = e.getValue().stream()
                        .sorted((a, b) -> {
                            boolean sa = Boolean.TRUE.equals(a.get("_showcased"));
                            boolean sb = Boolean.TRUE.equals(b.get("_showcased"));
                            if (sa != sb) return sb ? 1 : -1;
                            return Integer.compare((int) b.get("_weight"), (int) a.get("_weight"));
                        })
                        .limit(limitPerUser)
                        .map(m -> {
                            Map<String, Object> clean = new LinkedHashMap<>();
                            clean.put("code", m.get("code"));
                            clean.put("name", m.get("name"));
                            clean.put("icon", m.get("icon"));
                            clean.put("colorHex", m.get("colorHex"));
                            clean.put("rarity", m.get("rarity"));
                            clean.put("tier", m.get("tier"));
                            clean.put("tiered", m.get("tiered"));
                            return clean;
                        })
                        .toList();
                result.put(e.getKey(), sorted);
            }
        } catch (Exception ignored) {}

        return result;
    }

    public List<Map<String, Object>> getShowcaseBadgesForUser(UUID userId, int limit) {
        if (userId == null) return Collections.emptyList();
        return getShowcaseBadgesForUsers(List.of(userId), limit).getOrDefault(userId, Collections.emptyList());
    }

    private int rarityWeight(String rarity) {
        if (rarity == null) return 0;
        return switch (rarity.toUpperCase(Locale.ROOT)) {
            case "MYTHIC" -> 5;
            case "LEGENDARY" -> 4;
            case "EPIC" -> 3;
            case "RARE" -> 2;
            default -> 1;
        };
    }

    public void markBadgesNotified(UUID userId, List<String> codes) {
        ensureSchema();
        if (codes == null || codes.isEmpty()) return;
        for (String code : codes) {
            jdbcTemplate.update(
                    "UPDATE BLDizi_UserBadge SET Notified = 1, NotifiedTier = COALESCE(CurrentTier, 1) WHERE UserId = ? AND BadgeCode = ?",
                    userId.toString(), code);
        }
    }

    public boolean toggleShowcaseBadge(UUID userId, String badgeCode) {
        ensureSchema();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT IsShowcased FROM BLDizi_UserBadge WHERE UserId = ? AND BadgeCode = ?",
                userId.toString(), badgeCode);
        if (rows.isEmpty()) {
            return false;
        }
        boolean currentlyShowcased = Boolean.TRUE.equals(rows.get(0).get("IsShowcased"))
                || (rows.get(0).get("IsShowcased") instanceof Number n && n.intValue() == 1);

        if (currentlyShowcased) {
            jdbcTemplate.update(
                    "UPDATE BLDizi_UserBadge SET IsShowcased = 0 WHERE UserId = ? AND BadgeCode = ?",
                    userId.toString(), badgeCode);
            return true;
        }

        Integer showcasedCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM BLDizi_UserBadge WHERE UserId = ? AND IsShowcased = 1",
                Integer.class, userId.toString());
        if (showcasedCount != null && showcasedCount >= 4) {
            throw new IllegalStateException("Vitrinde en fazla 4 rozet sergileyebilirsiniz.");
        }

        jdbcTemplate.update(
                "UPDATE BLDizi_UserBadge SET IsShowcased = 1 WHERE UserId = ? AND BadgeCode = ?",
                userId.toString(), badgeCode);
        return true;
    }

    public void upsertSeriesRating(UUID userId, UUID seriesId, int rating) {
        ensureSchema();
        String sql = """
                IF EXISTS (SELECT 1 FROM BLDizi_SeriesRating WHERE UserId = ? AND SeriesId = ?)
                BEGIN
                    UPDATE BLDizi_SeriesRating SET Rating = ?, UpdatedAt = GETUTCDATE() WHERE UserId = ? AND SeriesId = ?
                END
                ELSE
                BEGIN
                    INSERT INTO BLDizi_SeriesRating (UserId, SeriesId, Rating, UpdatedAt) VALUES (?, ?, ?, GETUTCDATE())
                END
                """;
        jdbcTemplate.update(sql, userId.toString(), seriesId.toString(), rating, userId.toString(), seriesId.toString(),
                userId.toString(), seriesId.toString(), rating);
    }

    public Map<String, Object> getSeriesRatingSummary(UUID seriesId, UUID currentUserId) {
        ensureSchema();
        Map<String, Object> summary = new LinkedHashMap<>();
        try {
            Map<String, Object> row = jdbcTemplate.queryForMap(
                    "SELECT COUNT(*) AS cnt, COALESCE(AVG(CAST(Rating AS FLOAT)), 0) AS avgRating FROM BLDizi_SeriesRating WHERE SeriesId = ?",
                    seriesId.toString());
            summary.put("count", ((Number) row.get("cnt")).intValue());
            double avg = row.get("avgRating") instanceof Number n ? n.doubleValue() : 0.0;
            summary.put("average", Math.round(avg * 10.0) / 10.0);
        } catch (Exception e) {
            summary.put("count", 0);
            summary.put("average", 0.0);
        }

        Integer userRating = null;
        if (currentUserId != null) {
            try {
                userRating = jdbcTemplate.queryForObject(
                        "SELECT Rating FROM BLDizi_SeriesRating WHERE UserId = ? AND SeriesId = ?",
                        Integer.class, currentUserId.toString(), seriesId.toString());
            } catch (Exception ignored) {}
        }
        summary.put("userRating", userRating);
        return summary;
    }

    public boolean toggleFollowUser(UUID followerId, UUID targetUserId, boolean followerIsFounder) {
        ensureSchema();
        Integer exists = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM UserFollow WHERE FollowerId = ? AND TargetUserId = ?",
                Integer.class, followerId.toString(), targetUserId.toString());
        if (exists != null && exists > 0) {
            jdbcTemplate.update("DELETE FROM UserFollow WHERE FollowerId = ? AND TargetUserId = ?",
                    followerId.toString(), targetUserId.toString());
            return false;
        }
        jdbcTemplate.update("INSERT INTO UserFollow (FollowerId, TargetUserId) VALUES (?, ?)",
                followerId.toString(), targetUserId.toString());
        if (followerIsFounder) {
            recordUniqueEvent(targetUserId, "FOUNDERS_FAVORITE", followerId.toString());
        }
        return true;
    }

    public boolean isFollowing(UUID followerId, UUID targetUserId) {
        ensureSchema();
        try {
            Integer count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM UserFollow WHERE FollowerId = ? AND TargetUserId = ?",
                    Integer.class, followerId.toString(), targetUserId.toString());
            return count != null && count > 0;
        } catch (Exception e) {
            return false;
        }
    }

    public int getFollowerCount(UUID userId) {
        ensureSchema();
        try {
            Integer count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM UserFollow UF JOIN Person P ON UF.FollowerId = P.ID WHERE UF.TargetUserId = ? AND (P.isBanned = 0 OR P.isBanned IS NULL)",
                    Integer.class, userId.toString());
            return count != null ? count : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    public int getFollowingCount(UUID userId) {
        ensureSchema();
        try {
            Integer count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM UserFollow UF JOIN Person P ON UF.TargetUserId = P.ID WHERE UF.FollowerId = ? AND (P.isBanned = 0 OR P.isBanned IS NULL)",
                    Integer.class, userId.toString());
            return count != null ? count : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    public List<Map<String, Object>> getFollowUsers(UUID userId, boolean followers, UUID viewerId) {
        ensureSchema();
        String joinColumn = followers ? "UF.FollowerId" : "UF.TargetUserId";
        String whereColumn = followers ? "UF.TargetUserId" : "UF.FollowerId";
        String sql = """
                SELECT
                    P.ID AS id,
                    P.nickname AS nickname,
                    P.role AS role,
                    P.isVerified AS isVerified,
                    P.blAvatarFrame AS avatarFrame,
                    UF.CreatedAt AS followedAt
                FROM UserFollow UF
                JOIN Person P ON %s = P.ID
                WHERE %s = ? AND (P.isBanned = 0 OR P.isBanned IS NULL)
                ORDER BY UF.CreatedAt DESC
                """.formatted(joinColumn, whereColumn);

        Set<UUID> viewerFollowing = viewerId != null ? getFollowingIdSet(viewerId) : Collections.emptySet();
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, userId.toString());
            List<Map<String, Object>> result = new ArrayList<>();
            for (Map<String, Object> row : rows) {
                UUID uid = UUID.fromString(String.valueOf(row.get("id")));
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", uid.toString());
                item.put("nickname", row.get("nickname"));
                item.put("role", row.get("role"));
                item.put("isVerified", Boolean.TRUE.equals(row.get("isVerified"))
                        || (row.get("isVerified") instanceof Number n && n.intValue() == 1));
                item.put("avatarFrame", row.get("avatarFrame"));
                item.put("isOwn", viewerId != null && viewerId.equals(uid));
                item.put("isFollowing", viewerFollowing.contains(uid));
                result.add(item);
            }
            return result;
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    public Set<UUID> getFollowingIdSet(UUID followerId) {
        ensureSchema();
        try {
            List<String> ids = jdbcTemplate.queryForList(
                    "SELECT TargetUserId FROM UserFollow WHERE FollowerId = ?",
                    String.class, followerId.toString());
            Set<UUID> set = new HashSet<>();
            for (String s : ids) {
                if (s != null) set.add(UUID.fromString(s));
            }
            return set;
        } catch (Exception e) {
            return Collections.emptySet();
        }
    }

    public static final Set<String> VALID_WATCH_STATUSES = Set.of("WATCHING", "COMPLETED");

    public Map<String, Object> resolveWatchStatusTarget(UUID rawContentId) {
        if (rawContentId == null) return Collections.emptyMap();
        ensureSchema();
        String idStr = rawContentId.toString();
        try {
            Integer movieCnt = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM Movie M WHERE M.ID = ? AND " + BL_MOVIE_PREDICATE, Integer.class, idStr);
            if (movieCnt != null && movieCnt > 0) {
                Map<String, Object> target = new LinkedHashMap<>();
                target.put("contentId", rawContentId);
                target.put("contentType", "movie");
                return target;
            }

            Integer seriesCnt = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM Series S WHERE S.ID = ? AND " + BL_SERIES_PREDICATE, Integer.class, idStr);
            if (seriesCnt != null && seriesCnt > 0) {
                Map<String, Object> target = new LinkedHashMap<>();
                target.put("contentId", rawContentId);
                target.put("contentType", "series");
                return target;
            }

            Integer episodeCnt = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM Episode E JOIN Series S ON E.SeriesId = S.ID WHERE E.ID = ? AND " + BL_SERIES_PREDICATE,
                    Integer.class, idStr);
            if (episodeCnt != null && episodeCnt > 0) {
                Map<String, Object> target = new LinkedHashMap<>();
                target.put("contentId", rawContentId);
                target.put("contentType", "episode");
                return target;
            }
        } catch (Exception ignored) {}
        return Collections.emptyMap();
    }

    public Map<String, Object> upsertWatchStatus(UUID userId, UUID rawContentId, String status) {
        ensureSchema();
        String normalized = status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
        if (!VALID_WATCH_STATUSES.contains(normalized)) {
            throw new IllegalArgumentException("Geçersiz izleme durumu.");
        }
        Map<String, Object> target = resolveWatchStatusTarget(rawContentId);
        if (target.isEmpty()) {
            throw new IllegalArgumentException("İçerik bulunamadı.");
        }
        UUID resolvedId = (UUID) target.get("contentId");
        String contentType = (String) target.get("contentType");
        String uid = userId.toString();
        String cid = resolvedId.toString();

        jdbcTemplate.update("""
                IF EXISTS (SELECT 1 FROM BLDizi_UserWatchStatus WHERE UserId = ? AND ContentId = ?)
                    UPDATE BLDizi_UserWatchStatus SET Status = ?, ContentType = ?, UpdatedAt = GETUTCDATE() WHERE UserId = ? AND ContentId = ?;
                ELSE
                    INSERT INTO BLDizi_UserWatchStatus (UserId, ContentId, ContentType, Status, UpdatedAt) VALUES (?, ?, ?, ?, GETUTCDATE());
                """, uid, cid, normalized, contentType, uid, cid, uid, cid, contentType, normalized);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("resolvedContentId", cid);
        res.put("resolvedContentType", contentType);
        res.put("status", normalized);
        return res;
    }

    public Map<String, Object> deleteWatchStatus(UUID userId, UUID rawContentId) {
        ensureSchema();
        Map<String, Object> target = resolveWatchStatusTarget(rawContentId);
        UUID resolvedId = target.isEmpty() ? rawContentId : (UUID) target.get("contentId");
        String contentType = target.isEmpty() ? null : (String) target.get("contentType");
        if (resolvedId != null) {
            jdbcTemplate.update("DELETE FROM BLDizi_UserWatchStatus WHERE UserId = ? AND ContentId = ?",
                    userId.toString(), resolvedId.toString());
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("resolvedContentId", resolvedId != null ? resolvedId.toString() : null);
        res.put("resolvedContentType", contentType);
        res.put("status", null);
        return res;
    }

    public Map<String, Object> getWatchStatusForContent(UUID userId, UUID rawContentId) {
        ensureSchema();
        Map<String, Object> target = resolveWatchStatusTarget(rawContentId);
        UUID resolvedId = target.isEmpty() ? rawContentId : (UUID) target.get("contentId");
        String contentType = target.isEmpty() ? null : (String) target.get("contentType");
        String currentStatus = null;
        if (userId != null && resolvedId != null) {
            try {
                List<String> rows = jdbcTemplate.queryForList(
                        "SELECT TOP 1 Status FROM BLDizi_UserWatchStatus WHERE UserId = ? AND ContentId = ?",
                        String.class, userId.toString(), resolvedId.toString());
                if (!rows.isEmpty()) {
                    currentStatus = rows.get(0);
                }
            } catch (Exception ignored) {}
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("resolvedContentId", resolvedId != null ? resolvedId.toString() : null);
        res.put("resolvedContentType", contentType);
        res.put("status", currentStatus);
        return res;
    }

    public Map<String, String> getEpisodeWatchStatusesBySeries(UUID userId, UUID seriesId) {
        ensureSchema();
        Map<String, String> statuses = new LinkedHashMap<>();
        if (userId == null || seriesId == null) return statuses;
        try {
            String sql = """
                    SELECT CAST(W.ContentId AS VARCHAR(36)) AS episodeId, W.Status AS status
                    FROM BLDizi_UserWatchStatus W
                    JOIN Episode E ON W.ContentId = E.ID
                    JOIN Series S ON E.SeriesId = S.ID
                    WHERE W.UserId = ?
                      AND E.SeriesId = ?
                      AND W.ContentType = 'episode'
                      AND W.Status IN ('WATCHING', 'COMPLETED')
                      AND %s
                    """.formatted(BL_SERIES_PREDICATE);
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, userId.toString(), seriesId.toString());
            for (Map<String, Object> r : rows) {
                Object eid = r.get("episodeId");
                Object st = r.get("status");
                if (eid != null && st != null) {
                    statuses.put(String.valueOf(eid).toLowerCase(Locale.ROOT), String.valueOf(st));
                }
            }
        } catch (Exception ignored) {}
        return statuses;
    }

    public List<Map<String, Object>> getUserWatchStatuses(UUID userId) {
        ensureSchema();
        if (userId == null) return Collections.emptyList();
        try {
            String sql = """
                    SELECT
                        CAST(W.ContentId AS VARCHAR(36)) AS contentId,
                        W.ContentType AS contentType,
                        W.Status AS status,
                        W.UpdatedAt AS updatedAt,
                        CASE
                            WHEN W.ContentType = 'episode' THEN
                                CONCAT(COALESCE(SE.name, E.name, 'Dizi'), ' - ', E.SeasonNumber, '. Sezon ', E.EpisodeNumber, '. Bölüm')
                            ELSE COALESCE(M.name, S.name, 'İçerik')
                        END AS title,
                        COALESCE(M.slug, S.slug, E.slug) AS slug,
                        M.ReleaseYear AS releaseYear,
                        CAST(COALESCE(M.ID, S.ID, SE.ID, E.ID) AS VARCHAR(36)) AS imageId
                    FROM BLDizi_UserWatchStatus W
                    LEFT JOIN Movie M ON W.ContentId = M.ID AND W.ContentType = 'movie'
                        AND (M.MovieType IN ('BL', 'GL') OR M.isBl = 1 OR EXISTS (SELECT 1 FROM MovieCategories MC_BL WHERE MC_BL.MovieID = M.ID AND MC_BL.CategoryID IN (52, 63)))
                    LEFT JOIN Series S ON W.ContentId = S.ID AND W.ContentType = 'series'
                        AND (S.SeriesType IN ('BL', 'GL') OR S.isBl = 1 OR EXISTS (SELECT 1 FROM SeriesCategories SC_BL WHERE SC_BL.SeriesID = S.ID AND SC_BL.CategoryID IN (52, 63)))
                    LEFT JOIN Episode E ON W.ContentId = E.ID AND W.ContentType = 'episode'
                    LEFT JOIN Series SE ON E.SeriesId = SE.ID
                        AND (SE.SeriesType IN ('BL', 'GL') OR SE.isBl = 1 OR EXISTS (SELECT 1 FROM SeriesCategories SC_BL2 WHERE SC_BL2.SeriesID = SE.ID AND SC_BL2.CategoryID IN (52, 63)))
                    WHERE W.UserId = ?
                      AND W.Status IN ('WATCHING', 'COMPLETED')
                      AND (M.ID IS NOT NULL OR S.ID IS NOT NULL OR SE.ID IS NOT NULL)
                    ORDER BY W.UpdatedAt DESC
                    """;
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, userId.toString());
            List<Map<String, Object>> items = new ArrayList<>();
            for (Map<String, Object> row : rows) {
                Map<String, Object> item = new LinkedHashMap<>();
                String cid = row.get("contentId") != null ? String.valueOf(row.get("contentId")) : "";
                String imageId = row.get("imageId") != null ? String.valueOf(row.get("imageId")) : cid;
                item.put("contentId", cid);
                item.put("contentType", row.get("contentType"));
                item.put("status", row.get("status"));
                item.put("title", row.get("title"));
                item.put("slug", row.get("slug"));
                item.put("releaseYear", row.get("releaseYear"));
                item.put("image", imageId.isEmpty() ? "/elements/img/default_movie.jpg" : "/media/image/" + imageId);
                Object updated = row.get("updatedAt");
                if (updated instanceof java.sql.Timestamp ts) {
                    item.put("updatedAt", ts.toInstant().toString());
                } else {
                    item.put("updatedAt", updated != null ? String.valueOf(updated) : null);
                }
                items.add(item);
            }
            return items;
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    public Set<String> getRevokedBadgeCodes(UUID userId) {
        ensureSchema();
        if (userId == null) return Collections.emptySet();
        try {
            List<String> keys = jdbcTemplate.queryForList(
                    "SELECT EventKey FROM BLDizi_UserBadgeEvent WHERE UserId = ? AND EventKey LIKE 'REVOKED_%'",
                    String.class, userId.toString());
            Set<String> codes = new HashSet<>();
            for (String k : keys) {
                if (k != null && k.startsWith("REVOKED_") && k.length() > 8) {
                    codes.add(k.substring(8));
                }
            }
            return codes;
        } catch (Exception e) {
            return Collections.emptySet();
        }
    }

    public JdbcTemplate getJdbcTemplate() {
        return jdbcTemplate;
    }
}
