package com.ses.bldizi.controller;

import com.ses.bldizi.service.BadgeService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/saved")
@SuppressWarnings({"SqlResolve", "SqlNoDataSourceInspection"})
public class SavedController {

    private static final Logger logger = LoggerFactory.getLogger(SavedController.class);
    private final JdbcTemplate jdbcTemplate;
    private final BadgeService badgeService;

    public SavedController(JdbcTemplate jdbcTemplate, BadgeService badgeService) {
        this.jdbcTemplate = jdbcTemplate;
        this.badgeService = badgeService;
        ensureSchema();
    }

    private void ensureSchema() {
        try {
            jdbcTemplate.execute("""
                    IF NOT EXISTS (SELECT * FROM sysobjects WHERE name='BLDizi_UserLists' AND xtype='U')
                    BEGIN
                        CREATE TABLE BLDizi_UserLists (
                            ID UNIQUEIDENTIFIER DEFAULT NEWID() PRIMARY KEY,
                            UserID UNIQUEIDENTIFIER NOT NULL,
                            Name NVARCHAR(100) NOT NULL,
                            CreatedAt DATETIME DEFAULT GETDATE() NOT NULL,
                            CONSTRAINT FK_BLDizi_UserLists_Person FOREIGN KEY (UserID) REFERENCES Person(ID) ON DELETE CASCADE
                        );
                    END
                    """);

            jdbcTemplate.execute("""
                    IF NOT EXISTS (SELECT * FROM sys.indexes WHERE name = 'idx_bldizi_userlists_user' AND object_id = OBJECT_ID('BLDizi_UserLists'))
                    BEGIN
                        CREATE NONCLUSTERED INDEX idx_bldizi_userlists_user ON BLDizi_UserLists(UserID);
                    END
                    """);

            jdbcTemplate.execute("""
                    IF NOT EXISTS (SELECT * FROM sys.indexes WHERE name = 'idx_bldizi_userlists_user_name' AND object_id = OBJECT_ID('BLDizi_UserLists'))
                    BEGIN
                        CREATE UNIQUE NONCLUSTERED INDEX idx_bldizi_userlists_user_name ON BLDizi_UserLists(UserID, Name);
                    END
                    """);

            jdbcTemplate.execute("""
                    IF NOT EXISTS (SELECT * FROM sysobjects WHERE name='BLDizi_UserListItems' AND xtype='U')
                    BEGIN
                        CREATE TABLE BLDizi_UserListItems (
                            ID UNIQUEIDENTIFIER DEFAULT NEWID() PRIMARY KEY,
                            ListID UNIQUEIDENTIFIER NOT NULL,
                            VideoID UNIQUEIDENTIFIER NOT NULL,
                            VideoType NVARCHAR(20) NOT NULL,
                            AddedAt DATETIME DEFAULT GETDATE() NOT NULL,
                            CONSTRAINT FK_BLDizi_UserListItems_List FOREIGN KEY (ListID) REFERENCES BLDizi_UserLists(ID) ON DELETE CASCADE
                        );
                    END
                    """);

            jdbcTemplate.execute("""
                    IF NOT EXISTS (SELECT * FROM sys.indexes WHERE name = 'idx_bldizi_userlistitems_list' AND object_id = OBJECT_ID('BLDizi_UserListItems'))
                    BEGIN
                        CREATE NONCLUSTERED INDEX idx_bldizi_userlistitems_list ON BLDizi_UserListItems(ListID);
                    END
                    """);

            jdbcTemplate.execute("""
                    IF NOT EXISTS (SELECT * FROM sys.indexes WHERE name = 'idx_bldizi_userlistitems_unique' AND object_id = OBJECT_ID('BLDizi_UserListItems'))
                    BEGIN
                        CREATE UNIQUE NONCLUSTERED INDEX idx_bldizi_userlistitems_unique ON BLDizi_UserListItems(ListID, VideoID);
                    END
                    """);
            logger.info("BLDizi_UserLists and BLDizi_UserListItems schemas ensured successfully.");
        } catch (Exception e) {
            logger.error("Error creating BLDizi_UserLists schemas: {}", e.getMessage(), e);
        }
    }

    private String resolveCookie(String cookie, HttpServletRequest request) {
        if (cookie != null && !cookie.trim().isEmpty()) {
            return cookie.trim();
        }
        if (request != null && request.getCookies() != null) {
            for (Cookie c : request.getCookies()) {
                if ("wdiAuth".equals(c.getName()) && c.getValue() != null && !c.getValue().trim().isEmpty()) {
                    return c.getValue().trim();
                }
            }
        }
        return null;
    }

    private UUID resolveUserId(String cookie, HttpServletRequest request) {
        String token = resolveCookie(cookie, request);
        if (token == null || token.isEmpty()) {
            return null;
        }
        try {
            UUID possibleId = UUID.fromString(token);
            Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM Person WHERE ID = ?", Integer.class,
                    possibleId.toString());
            if (count != null && count > 0) return possibleId;
        } catch (Exception ignored) {}

        try {
            String sql = "SELECT [dbo].[ResolveUserIdByCookie](TRY_CAST(? AS UNIQUEIDENTIFIER))";
            String idStr = jdbcTemplate.queryForObject(sql, String.class, token);
            if (idStr != null) return UUID.fromString(idStr);
        } catch (Exception ignored) {}

        try {
            String sql = "SELECT UserId FROM [dbo].[UserSession] WHERE Token = ? AND ExpiresAt > GETDATE()";
            String idStr = jdbcTemplate.queryForObject(sql, String.class, token);
            return idStr != null ? UUID.fromString(idStr) : null;
        } catch (Exception ignored) {}

        return null;
    }

    @GetMapping("/loaded")
    public ResponseEntity<List<Map<String, Object>>> getLoadedEpisodes() {
        try {
            List<Map<String, Object>> result;
            try {
                result = jdbcTemplate.queryForList("EXEC GetUpcoming 'Upcoming', 'bldizi'");
            } catch (Exception ex) {
                result = jdbcTemplate.queryForList("EXEC GetUpcoming 'Upcoming'");
            }
            if (result.isEmpty()) {
                try {
                    result = jdbcTemplate.queryForList("EXEC GetUpcoming 'Loaded', 'bldizi'");
                } catch (Exception ignored) {
                }
            }
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.ok(new ArrayList<>());
        }
    }

    @GetMapping("/lists")
    public ResponseEntity<?> getLists(
            @CookieValue(value = "wdiAuth", required = false) String cookie,
            HttpServletRequest request) {

        try {
            UUID userId = resolveUserId(cookie, request);
            if (userId == null) {
                return ResponseEntity.status(401)
                        .body(Map.of("Result", 0, "Message", "User not found or session expired"));
            }

            String sql = """
                    SELECT
                        L.Name as ListName,
                        L.ID as ListID,
                        CASE
                            WHEN COALESCE(M.ID, S.ID, UM.ID, US.ID, U.ID) IS NOT NULL
                                THEN COALESCE(M.ID, S.ID, UM.ID, US.ID, I.VideoID)
                            ELSE NULL
                        END as VideoID,
                        COALESCE(M.name, S.name, UM.name, US.name, U.Name) as VideoName,
                        COALESCE(M.ReleaseYear, YEAR(S.uploadDate), UM.ReleaseYear, YEAR(US.uploadDate), U.ReleaseYear, YEAR(U.[Datetime])) as Year,
                        CASE
                            WHEN I.VideoType = 'movie' OR UM.ID IS NOT NULL THEN (
                                SELECT STRING_AGG(C.Name, ', ')
                                FROM Categories C
                                JOIN MovieCategories MC ON MC.CategoryID = C.ID
                                WHERE MC.MovieID = COALESCE(M.ID, UM.ID)
                            )
                            WHEN I.VideoType = 'series' OR US.ID IS NOT NULL THEN (
                                SELECT STRING_AGG(C.Name, ', ')
                                FROM Categories C
                                JOIN SeriesCategories SC ON SC.CategoryID = C.ID
                                WHERE SC.SeriesID = COALESCE(S.ID, US.ID)
                            )
                            WHEN I.VideoType = 'upcoming' AND U.ID IS NOT NULL THEN
                                COALESCE(NULLIF(U.Categories, ''), CASE WHEN LOWER(COALESCE(U.Type, '')) = 'movie' THEN 'Yakında • Film' ELSE 'Yakında • Dizi' END)
                        END as Category,
                        COALESCE(M.slug, S.slug, UM.slug, US.slug, NULLIF(U.Slug, ''), CAST(U.ID AS NVARCHAR(36))) as slug,
                        CASE
                            WHEN UM.ID IS NOT NULL THEN 'movie'
                            WHEN US.ID IS NOT NULL THEN 'series'
                            ELSE I.VideoType
                        END as Type
                    FROM BLDizi_UserLists L
                    LEFT JOIN BLDizi_UserListItems I ON I.ListID = L.ID
                    LEFT JOIN Movie M ON I.VideoID = M.ID AND I.VideoType = 'movie'
                    LEFT JOIN Series S ON I.VideoID = S.ID AND I.VideoType = 'series'
                    LEFT JOIN Upcoming U ON I.VideoID = U.ID AND I.VideoType = 'upcoming'
                    LEFT JOIN Movie UM ON U.ReferenceId = UM.ID
                    LEFT JOIN Episode UE ON U.ReferenceId = UE.ID
                    LEFT JOIN Series US ON COALESCE(UE.SeriesID, U.ReferenceId) = US.ID
                    WHERE L.UserID = ?
                    ORDER BY L.Name
                    """;

            List<Map<String, Object>> lists = jdbcTemplate.queryForList(sql, userId.toString());
            return ResponseEntity.ok(lists);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("Result", 0, "Message", "Error: " + e.getMessage()));
        }
    }

    @PostMapping("/create")
    public ResponseEntity<?> createList(
            @RequestParam("title") String title,
            @CookieValue(value = "wdiAuth", required = false) String cookie,
            HttpServletRequest request) {

        try {
            UUID userId = resolveUserId(cookie, request);
            if (userId == null)
                return ResponseEntity.status(401).build();

            if (title == null || title.isBlank())
                return ResponseEntity.badRequest().body(Map.of("Result", 0, "Message", "Liste adı boş olamaz"));

            String cleanTitle = title.trim();

            Integer count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM BLDizi_UserLists WHERE UserID = ? AND Name = ?",
                    Integer.class, userId.toString(), cleanTitle);

            if (count != null && count > 0) {
                return ResponseEntity.ok(Map.of("Result", 0, "Message", "Bu isimde bir listeniz zaten var"));
            }

            try {
                jdbcTemplate.update("INSERT INTO BLDizi_UserLists (UserID, Name) VALUES (?, ?)", userId.toString(), cleanTitle);
            } catch (DuplicateKeyException dke) {
                return ResponseEntity.ok(Map.of("Result", 0, "Message", "Bu isimde bir listeniz zaten var"));
            }

            return ResponseEntity.ok(Map.of("Result", 1, "Message", "Liste oluşturuldu"));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("Result", 0, "Message", "Hata: " + e.getMessage()));
        }
    }

    @PostMapping("/add")
    public ResponseEntity<?> addToList(
            @RequestParam("title") String title,
            @RequestParam("videoId") String videoIdStr,
            @CookieValue(value = "wdiAuth", required = false) String cookie,
            HttpServletRequest request) {

        try {
            UUID userId = resolveUserId(cookie, request);
            if (userId == null)
                return ResponseEntity.status(401).build();
            UUID videoId;
            try {
                videoId = UUID.fromString(videoIdStr);
            } catch (Exception e) {
                return ResponseEntity.ok(Map.of("Result", 0, "Message", "Geçersiz Video ID."));
            }

            List<Map<String, Object>> listRows = jdbcTemplate.queryForList(
                    "SELECT ID FROM BLDizi_UserLists WHERE UserID = ? AND Name = ?",
                    userId.toString(), title.trim());

            if (listRows.isEmpty()) {
                return ResponseEntity.ok(Map.of("Result", 0, "Message", "List not found"));
            }

            Object listIdObj = listRows.getFirst().get("ID");
            UUID listId = UUID.fromString(listIdObj.toString());

            ListTarget resolved = resolveListTarget(videoId);
            if (resolved == null) {
                return ResponseEntity.ok(Map.of("Result", 0, "Message", "Video not found"));
            }
            UUID targetId = resolved.targetId();
            String videoType = resolved.videoType();

            Integer already = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM BLDizi_UserListItems WHERE ListID = ? AND VideoID = ?",
                    Integer.class, listId, targetId.toString());

            if (already != null && already > 0)
                return ResponseEntity.ok(Map.of("Result", 1, "Message", "Already in list"));

            try {
                jdbcTemplate.update(
                        "INSERT INTO BLDizi_UserListItems (ListID, VideoID, VideoType) VALUES (?, ?, ?)",
                        listId, targetId.toString(), videoType);
            } catch (DuplicateKeyException dke) {
                return ResponseEntity.ok(Map.of("Result", 1, "Message", "Already in list"));
            }

            List<Map<String, Object>> newlyUnlocked = Collections.emptyList();
            try {
                badgeService.evaluateUserBadges(userId);
                newlyUnlocked = badgeService.getPendingNotifications(userId);
            } catch (Exception ignored) {}

            return ResponseEntity.ok(Map.of("Result", 1, "Message", "Added to list", "newlyUnlocked", newlyUnlocked));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("Result", 0, "Message", "Error: " + e.getMessage()));
        }
    }

    @PostMapping("/remove")
    public ResponseEntity<?> removeFromList(
            @RequestParam("videoId") String videoIdStr,
            @CookieValue(value = "wdiAuth", required = false) String cookie,
            HttpServletRequest request) {

        try {
            UUID userId = resolveUserId(cookie, request);
            if (userId == null)
                return ResponseEntity.status(401).build();
            UUID videoId;
            try {
                videoId = UUID.fromString(videoIdStr);
            } catch (Exception e) {
                return ResponseEntity.ok(Map.of("Result", 0, "Message", "Geçersiz Video ID."));
            }
            ListTarget resolved = resolveListTarget(videoId);
            UUID targetId = resolved != null ? resolved.targetId() : videoId;

            jdbcTemplate.update("""
                    DELETE FROM BLDizi_UserListItems
                    WHERE (VideoID = ? OR VideoID = ?)
                      AND ListID IN (SELECT ID FROM BLDizi_UserLists WHERE UserID = ?)
                    """, videoId.toString(), targetId.toString(), userId.toString());

            return ResponseEntity.ok(Map.of("Result", 1, "Message", "Removed from lists"));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("Result", 0, "Message", "Error: " + e.getMessage()));
        }
    }

    private record ListTarget(UUID targetId, String videoType) {}

    private ListTarget resolveListTarget(UUID videoId) {
        Integer existMovie = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM Movie WHERE ID = ?", Integer.class, videoId.toString());
        if (existMovie != null && existMovie > 0) {
            return new ListTarget(videoId, "movie");
        }

        Integer existSeries = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM Series WHERE ID = ?", Integer.class, videoId.toString());
        if (existSeries != null && existSeries > 0) {
            return new ListTarget(videoId, "series");
        }

        try {
            String seriesIdStr = jdbcTemplate.queryForObject(
                    "SELECT SeriesID FROM Episode WHERE ID = ?", String.class, videoId.toString());
            if (seriesIdStr != null) {
                return new ListTarget(UUID.fromString(seriesIdStr), "series");
            }
        } catch (Exception ignored) {}

        try {
            List<Map<String, Object>> upcomings = jdbcTemplate.queryForList(
                    "SELECT TOP 1 ID, ReferenceId FROM Upcoming WHERE ID = ?", videoId.toString());
            if (!upcomings.isEmpty()) {
                Object refObj = upcomings.getFirst().get("ReferenceId");
                if (refObj != null) {
                    UUID refId = UUID.fromString(refObj.toString());
                    if (!refId.equals(videoId)) {
                        ListTarget resolved = resolveListTarget(refId);
                        if (resolved != null) {
                            return resolved;
                        }
                    }
                }
                return new ListTarget(videoId, "upcoming");
            }
        } catch (Exception ignored) {}

        return null;
    }

    @PostMapping("/delete-list")
    public ResponseEntity<?> deleteList(
            @RequestParam(value = "title", required = false) String titleParam,
            @CookieValue(value = "wdiAuth", required = false) String cookie,
            HttpServletRequest request) {
        try {
            UUID userId = resolveUserId(cookie, request);
            if (userId == null)
                return ResponseEntity.status(401).build();

            String title = titleParam;
            if (title == null || title.isBlank()) {
                title = request.getParameter("title");
            }
            if (title == null || title.isBlank()) {
                return ResponseEntity.badRequest().body(Map.of("Result", 0, "Message", "Liste adı belirtilmedi"));
            }

            jdbcTemplate.update("DELETE FROM BLDizi_UserLists WHERE UserID = ? AND Name = ?", userId.toString(), title.trim());
            return ResponseEntity.ok(Map.of("Result", 1, "Message", "List deleted"));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("Result", 0, "Message", "Error: " + e.getMessage()));
        }
    }

    @PostMapping("/rename-list")
    public ResponseEntity<?> renameList(
            @RequestParam("title") String title,
            @RequestParam("newTitle") String newTitle,
            @CookieValue(value = "wdiAuth", required = false) String cookie,
            HttpServletRequest request) {
        try {
            UUID userId = resolveUserId(cookie, request);
            if (userId == null)
                return ResponseEntity.status(401).build();

            if (newTitle == null || newTitle.isBlank()) {
                return ResponseEntity.badRequest().body(Map.of("Result", 0, "Message", "Yeni liste adı boş olamaz"));
            }

            String cleanNew = newTitle.trim();
            String cleanOld = title.trim();

            if (cleanNew.equalsIgnoreCase(cleanOld)) {
                return ResponseEntity.ok(Map.of("Result", 1, "Message", "List renamed"));
            }

            Integer count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM BLDizi_UserLists WHERE UserID = ? AND Name = ?",
                    Integer.class, userId.toString(), cleanNew);
            if (count != null && count > 0) {
                return ResponseEntity.ok(Map.of("Result", 0, "Message", "Bu isimde bir listeniz zaten var"));
            }

            try {
                jdbcTemplate.update("UPDATE BLDizi_UserLists SET Name = ? WHERE UserID = ? AND Name = ?", cleanNew,
                        userId.toString(), cleanOld);
            } catch (DuplicateKeyException dke) {
                return ResponseEntity.ok(Map.of("Result", 0, "Message", "Bu isimde bir listeniz zaten var"));
            }

            return ResponseEntity.ok(Map.of("Result", 1, "Message", "List renamed"));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("Result", 0, "Message", "Error: " + e.getMessage()));
        }
    }
}
