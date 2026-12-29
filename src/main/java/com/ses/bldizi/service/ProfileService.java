package com.ses.bldizi.service;

import com.ses.bldizi.model.Person;
import com.ses.bldizi.repository.BadgeRepository;
import com.ses.bldizi.repository.MessageRepository;
import com.ses.bldizi.repository.PersonRepository;
import com.ses.bldizi.repository.WatchHistoryRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
@SuppressWarnings({"SqlResolve", "SqlNoDataSourceInspection"})
public class ProfileService {

    private final PersonRepository personRepository;
    private final WatchHistoryRepository watchHistoryRepository;
    private final MessageRepository messageRepository;
    private final BadgeRepository badgeRepository;
    private final BadgeService badgeService;
    private final JdbcTemplate jdbcTemplate;

    public ProfileService(PersonRepository personRepository,
                          WatchHistoryRepository watchHistoryRepository,
                          MessageRepository messageRepository,
                          BadgeRepository badgeRepository,
                          BadgeService badgeService,
                          JdbcTemplate jdbcTemplate) {
        this.personRepository = personRepository;
        this.watchHistoryRepository = watchHistoryRepository;
        this.messageRepository = messageRepository;
        this.badgeRepository = badgeRepository;
        this.badgeService = badgeService;
        this.jdbcTemplate = jdbcTemplate;
    }

    public Map<String, Object> buildProfileData(String targetNickname, String authCookie) {
        UUID viewerId = personRepository.findUserIdByCookie(authCookie);
        boolean isAuthenticated = viewerId != null;

        Optional<Person> targetOpt;
        if (targetNickname == null || targetNickname.isBlank()) {
            if (viewerId == null) {
                return Map.of("status", 401, "message", "Oturum açmanız gerekiyor.");
            }
            targetOpt = personRepository.findById(viewerId);
        } else {
            targetOpt = personRepository.findByNickname(targetNickname.trim());
        }

        if (targetOpt.isEmpty()) {
            return Map.of("status", 404, "message", "Kullanıcı bulunamadı.");
        }

        Person target = targetOpt.get();
        boolean isOwnProfile = viewerId != null && viewerId.equals(target.getId());

        if (target.isDeleted() || (target.isBanned() && !isOwnProfile)) {
            return Map.of("status", 404, "message", "Bu profil kullanılamıyor.");
        }

        boolean profileVisible = isOwnProfile || target.isProfilePublic();
        boolean canViewHistory = profileVisible && (isOwnProfile || target.isShowWatchHistory());
        boolean canViewLists = profileVisible && (isOwnProfile || target.isShowLists());
        boolean canViewComments = profileVisible && (isOwnProfile || target.isShowComments());
        boolean canViewRequests = profileVisible && (isOwnProfile || target.isShowRequests());

        Map<String, Object> profileMap = new LinkedHashMap<>();
        profileMap.put("id", target.getId().toString());
        profileMap.put("nickname", target.getNickname());
        profileMap.put("role", target.getRole() != null ? target.getRole() : "USER");
        profileMap.put("isVerified", target.isVerified());
        profileMap.put("bio", (profileVisible && target.getBio() != null) ? target.getBio() : "");
        profileMap.put("createdAt", target.getCreatedAt() != null ? target.getCreatedAt().toString() : null);
        profileMap.put("allowMessages", target.isAllowMessages());
        profileMap.put("isProfilePublic", target.isProfilePublic());
        profileMap.put("isOwnProfile", isOwnProfile);
        profileMap.put("isAuthenticated", isAuthenticated);

        if (isAuthenticated && !isOwnProfile) {
            boolean blockedByMe = false;
            boolean blockedByThem = false;
            boolean isFollowing = false;
            try {
                blockedByMe = messageRepository.isBlockedByMe(viewerId, target.getId());
                blockedByThem = messageRepository.isBlockedByMe(target.getId(), viewerId);
                isFollowing = badgeRepository.isFollowing(viewerId, target.getId());
            } catch (Exception ignored) {}
            profileMap.put("isBlockedByMe", blockedByMe);
            profileMap.put("isBlockedByThem", blockedByThem);
            profileMap.put("isFollowing", isFollowing);
        } else {
            profileMap.put("isBlockedByMe", false);
            profileMap.put("isBlockedByThem", false);
            profileMap.put("isFollowing", false);
        }

        Map<String, Object> privacyMap = new LinkedHashMap<>();
        privacyMap.put("isProfilePublic", target.isProfilePublic());
        privacyMap.put("showWatchHistory", target.isShowWatchHistory());
        privacyMap.put("showLists", target.isShowLists());
        privacyMap.put("showComments", target.isShowComments());
        privacyMap.put("showRequests", target.isShowRequests());
        profileMap.put("privacy", privacyMap);

        Map<String, Object> badgesPayload = Collections.emptyMap();
        Map<String, Object> cosmeticsPayload = Collections.emptyMap();
        Integer followersCount = null;
        Integer followingCount = null;
        if (profileVisible) {
            try {
                badgesPayload = badgeService.getBadgesForProfile(target.getId());
                boolean hasExtendedCosmetics = target.getFrameColor() != null
                        || target.getBannerTheme() != null
                        || target.getBannerColor1() != null
                        || target.getBannerColor2() != null
                        || target.getNickColor() != null
                        || target.getNickGlow() != null;
                cosmeticsPayload = hasExtendedCosmetics
                        ? badgeService.getCosmeticsForUser(target.getId(), target)
                        : badgeService.getCosmeticsForUser(target.getId(), target.getAvatarFrame(), target.getProfileTitle());
                followersCount = badgeRepository.getFollowerCount(target.getId());
                followingCount = badgeRepository.getFollowingCount(target.getId());
            } catch (Exception ignored) {}
        }
        profileMap.put("followersCount", followersCount);
        profileMap.put("followingCount", followingCount);
        profileMap.put("badges", badgesPayload.getOrDefault("showcased", Collections.emptyList()));
        profileMap.put("badgesData", badgesPayload);
        profileMap.put("avatarFrame", cosmeticsPayload.get("activeFrame"));
        profileMap.put("profileTitle", cosmeticsPayload.get("activeTitle"));
        profileMap.put("bannerTheme", cosmeticsPayload.get("activeBannerTheme"));
        profileMap.put("activeBanner", cosmeticsPayload.get("activeBanner"));
        profileMap.put("frameColor", cosmeticsPayload.get("frameColor"));
        profileMap.put("bannerColor1", cosmeticsPayload.get("bannerColor1"));
        profileMap.put("bannerColor2", cosmeticsPayload.get("bannerColor2"));
        profileMap.put("nickColor", cosmeticsPayload.get("nickColor"));
        profileMap.put("nickGlow", cosmeticsPayload.get("nickGlow"));
        profileMap.put("rank", cosmeticsPayload.getOrDefault("rank", Collections.emptyMap()));
        profileMap.put("cosmetics", isOwnProfile ? cosmeticsPayload : Collections.emptyMap());
        Map<String, Object> achievementMeta = new LinkedHashMap<>();
        achievementMeta.put("enabled", profileVisible);
        achievementMeta.put("frameId", cosmeticsPayload.get("activeFrame"));
        achievementMeta.put("frameColor", cosmeticsPayload.get("frameColor"));
        achievementMeta.put("bannerTheme", cosmeticsPayload.get("activeBannerTheme"));
        achievementMeta.put("bannerColor1", cosmeticsPayload.get("bannerColor1"));
        achievementMeta.put("bannerColor2", cosmeticsPayload.get("bannerColor2"));
        achievementMeta.put("nickColor", cosmeticsPayload.get("nickColor"));
        achievementMeta.put("nickGlow", cosmeticsPayload.get("nickGlow"));
        achievementMeta.put("xp", badgesPayload.get("xp"));
        achievementMeta.put("level", badgesPayload.get("level"));
        achievementMeta.put("levelName", badgesPayload.get("levelName"));
        achievementMeta.put("showcaseSlots", 4);
        profileMap.put("achievementMeta", achievementMeta);

        Map<String, Object> stats = new LinkedHashMap<>();
        List<Map<String, Object>> historyItems = Collections.emptyList();
        List<Map<String, Object>> recentWatched = Collections.emptyList();

        List<Map<String, Object>> watchStatuses = Collections.emptyList();
        Map<String, Integer> watchStatusCounts = new LinkedHashMap<>();
        watchStatusCounts.put("watching", 0);
        watchStatusCounts.put("completed", 0);

        if (canViewHistory) {
            Map<String, Object> watchStats = fetchWatchStats(target.getId());
            stats.putAll(watchStats);
            try {
                List<Map<String, Object>> allHistory = watchHistoryRepository.getUserWatchHistory(target.getId());
                recentWatched = allHistory.size() > 6 ? allHistory.subList(0, 6) : allHistory;
                historyItems = allHistory.size() > 30 ? allHistory.subList(0, 30) : allHistory;
            } catch (Exception ignored) {}
            try {
                List<Map<String, Object>> fetchedStatuses = badgeRepository.getUserWatchStatuses(target.getId());
                if (fetchedStatuses != null) {
                    watchStatuses = fetchedStatuses;
                    for (Map<String, Object> ws : fetchedStatuses) {
                        String st = ws.get("status") != null ? String.valueOf(ws.get("status")) : "";
                        if ("WATCHING".equals(st)) {
                            watchStatusCounts.merge("watching", 1, Integer::sum);
                        } else if ("COMPLETED".equals(st)) {
                            watchStatusCounts.merge("completed", 1, Integer::sum);
                        }
                    }
                }
            } catch (Exception ignored) {}
        } else {
            stats.put("watchedCount", null);
            stats.put("watchedMoviesCount", null);
            stats.put("watchedEpisodesCount", null);
            stats.put("totalWatchMinutes", null);
        }

        List<Map<String, Object>> lists = Collections.emptyList();
        if (canViewLists) {
            Map<String, Object> listPayload = fetchUserLists(target.getId());
            stats.put("listsCount", listPayload.get("listsCount"));
            stats.put("savedItemsCount", listPayload.get("savedItemsCount"));
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> fetchedLists = (List<Map<String, Object>>) listPayload.get("lists");
            lists = fetchedLists != null ? fetchedLists : Collections.emptyList();
        } else {
            stats.put("listsCount", null);
            stats.put("savedItemsCount", null);
        }

        List<Map<String, Object>> comments = Collections.emptyList();
        if (canViewComments) {
            Map<String, Object> commentStats = fetchCommentStats(target.getId(), isOwnProfile);
            stats.put("commentsCount", commentStats.get("commentsCount"));
            stats.put("totalLikesReceived", commentStats.get("totalLikesReceived"));
            comments = fetchUserComments(target.getId(), isOwnProfile);
        } else {
            stats.put("commentsCount", null);
            stats.put("totalLikesReceived", null);
        }

        List<Map<String, Object>> requests = Collections.emptyList();
        if (canViewRequests) {
            Map<String, Object> reqStats = fetchRequestStats(target.getId());
            stats.put("requestsCount", reqStats.get("requestsCount"));
            stats.put("completedRequestsCount", reqStats.get("completedRequestsCount"));
            requests = fetchUserRequests(target.getId());
        } else {
            stats.put("requestsCount", null);
            stats.put("completedRequestsCount", null);
        }

        Map<String, Object> distributions = fetchDistributions(target.getId(), canViewHistory, canViewLists);

        Map<String, Object> visibility = new LinkedHashMap<>();
        visibility.put("profileVisible", profileVisible);
        visibility.put("historyVisible", canViewHistory);
        visibility.put("listsVisible", canViewLists);
        visibility.put("commentsVisible", canViewComments);
        visibility.put("requestsVisible", canViewRequests);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", 200);
        result.put("success", true);
        result.put("profile", profileMap);
        result.put("stats", stats);
        result.put("distributions", distributions);
        result.put("recentWatched", recentWatched);
        result.put("history", historyItems);
        result.put("watchStatuses", watchStatuses);
        result.put("watchStatusCounts", watchStatusCounts);
        result.put("lists", lists);
        result.put("comments", comments);
        result.put("requests", requests);
        result.put("visibility", visibility);
        result.put("followingFeed", isOwnProfile ? fetchFollowingFeed(target.getId()) : Collections.emptyList());

        return result;
    }

    public List<Map<String, Object>> fetchFollowingFeed(UUID viewerId) {
        if (viewerId == null) return Collections.emptyList();
        List<Map<String, Object>> feed = new ArrayList<>();

        try {
            String commentsFeedSql = """
                    SELECT TOP 15
                        'comment' AS activityType,
                        c.CreatedAt AS activityAt,
                        p.ID AS userId,
                        p.nickname AS nickname,
                        p.role AS role,
                        p.isVerified AS isVerified,
                        c.Text AS text,
                        c.Spoiler AS spoiler,
                        c.LikeCount AS likeCount,
                        COALESCE(
                            m.Name,
                            s.Name,
                            CASE WHEN e.ID IS NOT NULL THEN CONCAT(COALESCE(s_ep.Name, e.Name, 'Dizi'), ' - ', e.SeasonNumber, '. Sezon ', e.EpisodeNumber, '. Bölüm') ELSE NULL END,
                            u.Name,
                            'İçerik'
                        ) AS targetTitle,
                        COALESCE(m.Slug, e.Slug, s.Slug, u.Slug, CAST(c.ContentId AS VARCHAR(36))) AS targetSlug
                    FROM UserFollow uf
                    JOIN Person p ON uf.TargetUserId = p.ID
                    JOIN Comments c ON c.UserId = p.ID
                    LEFT JOIN Movie m ON c.ContentId = m.ID
                    LEFT JOIN Series s ON c.ContentId = s.ID
                    LEFT JOIN Episode e ON c.ContentId = e.ID
                    LEFT JOIN Series s_ep ON e.SeriesId = s_ep.ID
                    LEFT JOIN Upcoming u ON c.ContentId = u.ID
                    WHERE uf.FollowerId = ?
                      AND c.IsApproved = 1
                      AND (p.isBanned = 0 OR p.isBanned IS NULL)
                      AND (p.isProfilePublic = 1 OR p.isProfilePublic IS NULL)
                      AND (p.showComments = 1 OR p.showComments IS NULL)
                      AND (
                          (m.ID IS NOT NULL AND (m.MovieType IN ('BL', 'GL') OR m.isBl = 1 OR EXISTS (SELECT 1 FROM MovieCategories mc_bl WHERE mc_bl.MovieID = m.ID AND mc_bl.CategoryID IN (52, 63))))
                          OR (s.ID IS NOT NULL AND (s.SeriesType IN ('BL', 'GL') OR s.isBl = 1 OR EXISTS (SELECT 1 FROM SeriesCategories sc_bl WHERE sc_bl.SeriesID = s.ID AND sc_bl.CategoryID IN (52, 63))))
                          OR (s_ep.ID IS NOT NULL AND (s_ep.SeriesType IN ('BL', 'GL') OR s_ep.isBl = 1 OR EXISTS (SELECT 1 FROM SeriesCategories sc_bl2 WHERE sc_bl2.SeriesID = s_ep.ID AND sc_bl2.CategoryID IN (52, 63))))
                          OR (u.ID IS NOT NULL AND (u.isBl = 1 OR u.Genre IN ('BL', 'GL')))
                      )
                    ORDER BY c.CreatedAt DESC
                    """;
            for (Map<String, Object> row : jdbcTemplate.queryForList(commentsFeedSql, viewerId.toString())) {
                normalizeFeedTimestamp(row);
                feed.add(row);
            }
        } catch (Exception ignored) {}

        try {
            String listsFeedSql = """
                    SELECT TOP 10
                        'list' AS activityType,
                        L.CreatedAt AS activityAt,
                        p.ID AS userId,
                        p.nickname AS nickname,
                        p.role AS role,
                        p.isVerified AS isVerified,
                        L.Name AS targetTitle,
                        NULL AS targetSlug,
                        (SELECT COUNT(*) FROM BLDizi_UserListItems I WHERE I.ListID = L.ID) AS itemCount
                    FROM UserFollow uf
                    JOIN Person p ON uf.TargetUserId = p.ID
                    JOIN BLDizi_UserLists L ON L.UserID = p.ID
                    WHERE uf.FollowerId = ?
                      AND (p.isBanned = 0 OR p.isBanned IS NULL)
                      AND (p.isProfilePublic = 1 OR p.isProfilePublic IS NULL)
                      AND (p.showLists = 1 OR p.showLists IS NULL)
                    ORDER BY L.CreatedAt DESC
                    """;
            for (Map<String, Object> row : jdbcTemplate.queryForList(listsFeedSql, viewerId.toString())) {
                normalizeFeedTimestamp(row);
                feed.add(row);
            }
        } catch (Exception ignored) {}

        feed.sort((a, b) -> {
            String da = String.valueOf(a.getOrDefault("activityAt", ""));
            String db = String.valueOf(b.getOrDefault("activityAt", ""));
            return db.compareTo(da);
        });
        return feed.size() > 20 ? feed.subList(0, 20) : feed;
    }

    private void normalizeFeedTimestamp(Map<String, Object> row) {
        Object ts = row.get("activityAt");
        if (ts instanceof java.sql.Timestamp timestamp) {
            row.put("activityAt", timestamp.toInstant().toString());
        } else if (ts != null) {
            row.put("activityAt", ts.toString());
        }
    }

    private Map<String, Object> fetchWatchStats(UUID userId) {
        Map<String, Object> stats = new LinkedHashMap<>();
        try {
            String sql = """
                    SELECT
                        COUNT(*) AS totalCount,
                        COALESCE(SUM(CASE WHEN H.ContentType = 'movie' THEN 1 ELSE 0 END), 0) AS moviesCount,
                        COALESCE(SUM(CASE WHEN H.ContentType IN ('episode', 'series') THEN 1 ELSE 0 END), 0) AS episodesCount,
                        COALESCE(SUM(
                            CASE
                                WHEN H.ContentType = 'movie' THEN COALESCE(M.DurationMinutes, 0)
                                WHEN H.ContentType = 'episode' THEN COALESCE(E.DurationMinutes, 0)
                                ELSE 0
                            END
                        ), 0) AS totalMinutes
                    FROM BLDizi_UserWatchHistory H
                    LEFT JOIN Movie M ON H.ContentId = M.ID AND H.ContentType = 'movie'
                    LEFT JOIN Episode E ON H.ContentId = E.ID AND H.ContentType = 'episode'
                    WHERE H.UserID = ?
                    """;
            Map<String, Object> row = jdbcTemplate.queryForMap(sql, userId);
            stats.put("watchedCount", toInt(row.get("totalCount")));
            stats.put("watchedMoviesCount", toInt(row.get("moviesCount")));
            stats.put("watchedEpisodesCount", toInt(row.get("episodesCount")));
            stats.put("totalWatchMinutes", toInt(row.get("totalMinutes")));
        } catch (Exception e) {
            stats.put("watchedCount", 0);
            stats.put("watchedMoviesCount", 0);
            stats.put("watchedEpisodesCount", 0);
            stats.put("totalWatchMinutes", 0);
        }
        return stats;
    }

    private Map<String, Object> fetchUserLists(UUID userId) {
        Map<String, Object> result = new LinkedHashMap<>();
        List<Map<String, Object>> groupedLists = new ArrayList<>();
        int totalItems = 0;

        try {
            String sql = """
                    SELECT
                        L.ID AS ListID,
                        L.Name AS ListName,
                        L.CreatedAt AS CreatedAt,
                        CASE
                            WHEN COALESCE(M.ID, S.ID, UM.ID, US.ID, U.ID) IS NOT NULL
                                THEN COALESCE(M.ID, S.ID, UM.ID, US.ID, I.VideoID)
                            ELSE NULL
                        END AS VideoID,
                        CASE
                            WHEN UM.ID IS NOT NULL THEN 'movie'
                            WHEN US.ID IS NOT NULL THEN 'series'
                            ELSE I.VideoType
                        END AS VideoType,
                        I.AddedAt,
                        COALESCE(M.name, S.name, UM.name, US.name, U.Name) AS VideoName,
                        COALESCE(M.ReleaseYear, YEAR(S.uploadDate), UM.ReleaseYear, YEAR(US.uploadDate), U.ReleaseYear, YEAR(U.[Datetime])) AS Year,
                        COALESCE(M.slug, S.slug, UM.slug, US.slug, NULLIF(U.Slug, ''), CAST(U.ID AS NVARCHAR(36))) AS Slug
                    FROM BLDizi_UserLists L
                    LEFT JOIN BLDizi_UserListItems I ON I.ListID = L.ID
                    LEFT JOIN Movie M ON I.VideoID = M.ID AND I.VideoType = 'movie'
                    LEFT JOIN Series S ON I.VideoID = S.ID AND I.VideoType = 'series'
                    LEFT JOIN Upcoming U ON I.VideoID = U.ID AND I.VideoType = 'upcoming'
                    LEFT JOIN Movie UM ON U.ReferenceId = UM.ID
                    LEFT JOIN Episode UE ON U.ReferenceId = UE.ID
                    LEFT JOIN Series US ON COALESCE(UE.SeriesID, U.ReferenceId) = US.ID
                    WHERE L.UserID = ?
                    ORDER BY L.CreatedAt DESC, L.Name ASC, I.AddedAt DESC
                    """;

            List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, userId.toString());
            Map<String, Map<String, Object>> byListId = new LinkedHashMap<>();

            for (Map<String, Object> row : rows) {
                String listId = String.valueOf(row.get("ListID"));
                Map<String, Object> listObj = byListId.computeIfAbsent(listId, id -> {
                    Map<String, Object> map = new LinkedHashMap<>();
                    map.put("id", id);
                    map.put("name", row.get("ListName"));
                    map.put("createdAt", row.get("CreatedAt"));
                    map.put("items", new ArrayList<Map<String, Object>>());
                    map.put("itemCount", 0);
                    return map;
                });

                Object videoIdObj = row.get("VideoID");
                Object videoNameObj = row.get("VideoName");
                if (videoIdObj != null && videoNameObj != null) {
                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> items = (List<Map<String, Object>>) listObj.get("items");
                    int currentCount = (int) listObj.get("itemCount");
                    listObj.put("itemCount", currentCount + 1);
                    totalItems++;

                    if (items.size() < 250) {
                        Map<String, Object> item = new LinkedHashMap<>();
                        String vid = videoIdObj.toString();
                        item.put("videoId", vid);
                        item.put("title", videoNameObj.toString());
                        item.put("type", row.get("VideoType"));
                        item.put("year", row.get("Year"));
                        item.put("slug", row.get("Slug") != null ? row.get("Slug").toString() : vid);
                        item.put("image", "/media/image/" + vid);
                        items.add(item);
                    }
                }
            }

            groupedLists.addAll(byListId.values());
        } catch (Exception ignored) {}

        result.put("listsCount", groupedLists.size());
        result.put("savedItemsCount", totalItems);
        result.put("lists", groupedLists);
        return result;
    }

    private Map<String, Object> fetchCommentStats(UUID userId, boolean includePending) {
        Map<String, Object> stats = new LinkedHashMap<>();
        try {
            String sql = """
                    SELECT
                        COUNT(*) AS commentsCount,
                        COALESCE(SUM(c.LikeCount), 0) AS totalLikes
                    FROM Comments c
                    LEFT JOIN Movie m ON c.ContentId = m.ID
                    LEFT JOIN Series s ON c.ContentId = s.ID
                    LEFT JOIN Episode e ON c.ContentId = e.ID
                    LEFT JOIN Series s_ep ON e.SeriesId = s_ep.ID
                    LEFT JOIN Upcoming u ON c.ContentId = u.ID
                    WHERE c.UserId = ? AND (? = 1 OR c.IsApproved = 1)
                      AND (
                          (m.ID IS NOT NULL AND (m.MovieType IN ('BL', 'GL') OR m.isBl = 1 OR EXISTS (SELECT 1 FROM MovieCategories mc_bl WHERE mc_bl.MovieID = m.ID AND mc_bl.CategoryID IN (52, 63))))
                          OR (s.ID IS NOT NULL AND (s.SeriesType IN ('BL', 'GL') OR s.isBl = 1 OR EXISTS (SELECT 1 FROM SeriesCategories sc_bl WHERE sc_bl.SeriesID = s.ID AND sc_bl.CategoryID IN (52, 63))))
                          OR (s_ep.ID IS NOT NULL AND (s_ep.SeriesType IN ('BL', 'GL') OR s_ep.isBl = 1 OR EXISTS (SELECT 1 FROM SeriesCategories sc_bl2 WHERE sc_bl2.SeriesID = s_ep.ID AND sc_bl2.CategoryID IN (52, 63))))
                          OR (u.ID IS NOT NULL AND (u.isBl = 1 OR u.Genre IN ('BL', 'GL')))
                      )
                    """;
            Map<String, Object> row = jdbcTemplate.queryForMap(sql, userId.toString(), includePending ? 1 : 0);
            stats.put("commentsCount", toInt(row.get("commentsCount")));
            stats.put("totalLikesReceived", toInt(row.get("totalLikes")));
        } catch (Exception e) {
            stats.put("commentsCount", 0);
            stats.put("totalLikesReceived", 0);
        }
        return stats;
    }

    private List<Map<String, Object>> fetchUserComments(UUID userId, boolean includePending) {
        try {
            String sql = """
                    SELECT TOP 30
                        c.ID,
                        c.Text AS comment,
                        c.CreatedAt AS date,
                        c.Spoiler AS spoiler,
                        c.LikeCount AS likeCount,
                        c.IsApproved AS isApproved,
                        c.ContentId AS contentId,
                        COALESCE(
                            m.Name,
                            s.Name,
                            CASE
                                WHEN e.ID IS NOT NULL THEN CONCAT(COALESCE(s_ep.Name, e.Name, 'Dizi'), ' - ', e.SeasonNumber, '. Sezon ', e.EpisodeNumber, '. Bölüm')
                                ELSE NULL
                            END,
                            u.Name,
                            'İçerik'
                        ) AS contentName,
                        COALESCE(m.Slug, e.Slug, s.Slug, u.Slug, CAST(c.ContentId AS VARCHAR(36))) AS contentSlug,
                        CASE
                            WHEN m.ID IS NOT NULL THEN 'movie'
                            WHEN e.ID IS NOT NULL THEN 'episode'
                            WHEN s.ID IS NOT NULL THEN 'series'
                            WHEN u.ID IS NOT NULL THEN 'upcoming'
                            ELSE 'content'
                        END AS contentType
                    FROM Comments c
                    LEFT JOIN Movie m ON c.ContentId = m.ID
                    LEFT JOIN Series s ON c.ContentId = s.ID
                    LEFT JOIN Episode e ON c.ContentId = e.ID
                    LEFT JOIN Series s_ep ON e.SeriesId = s_ep.ID
                    LEFT JOIN Upcoming u ON c.ContentId = u.ID
                    WHERE c.UserId = ? AND (? = 1 OR c.IsApproved = 1)
                      AND (
                          (m.ID IS NOT NULL AND (m.MovieType IN ('BL', 'GL') OR m.isBl = 1 OR EXISTS (SELECT 1 FROM MovieCategories mc_bl WHERE mc_bl.MovieID = m.ID AND mc_bl.CategoryID IN (52, 63))))
                          OR (s.ID IS NOT NULL AND (s.SeriesType IN ('BL', 'GL') OR s.isBl = 1 OR EXISTS (SELECT 1 FROM SeriesCategories sc_bl WHERE sc_bl.SeriesID = s.ID AND sc_bl.CategoryID IN (52, 63))))
                          OR (s_ep.ID IS NOT NULL AND (s_ep.SeriesType IN ('BL', 'GL') OR s_ep.isBl = 1 OR EXISTS (SELECT 1 FROM SeriesCategories sc_bl2 WHERE sc_bl2.SeriesID = s_ep.ID AND sc_bl2.CategoryID IN (52, 63))))
                          OR (u.ID IS NOT NULL AND (u.isBl = 1 OR u.Genre IN ('BL', 'GL')))
                      )
                    ORDER BY c.CreatedAt DESC
                    """;
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, userId.toString(), includePending ? 1 : 0);
            for (Map<String, Object> row : rows) {
                Object ts = row.get("date");
                if (ts instanceof java.sql.Timestamp timestamp) {
                    row.put("date", timestamp.toInstant().toString());
                }
            }
            return rows;
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    private Map<String, Object> fetchRequestStats(UUID userId) {
        Map<String, Object> stats = new LinkedHashMap<>();
        try {
            String sql = """
                    SELECT
                        COUNT(*) AS totalCount,
                        COALESCE(SUM(CASE WHEN Status IN ('COMPLETED', 'APPROVED', 'EKLENDI') THEN 1 ELSE 0 END), 0) AS completedCount
                    FROM ContentRequest
                    WHERE UserId = ? AND (IsBl = 1 OR LOWER(COALESCE(Platform, '')) = 'bldizi')
                    """;
            Map<String, Object> row = jdbcTemplate.queryForMap(sql, userId.toString());
            stats.put("requestsCount", toInt(row.get("totalCount")));
            stats.put("completedRequestsCount", toInt(row.get("completedCount")));
        } catch (Exception e) {
            stats.put("requestsCount", 0);
            stats.put("completedRequestsCount", 0);
        }
        return stats;
    }

    private List<Map<String, Object>> fetchUserRequests(UUID userId) {
        try {
            String sql = """
                    SELECT TOP 30
                        CAST(Id AS VARCHAR(36)) AS id,
                        Title AS title,
                        ContentType AS contentType,
                        PosterUrl AS posterUrl,
                        ReleaseYear AS releaseYear,
                        Status AS status,
                        VoteCount AS voteCount,
                        CreatedAt AS createdAt
                    FROM ContentRequest
                    WHERE UserId = ? AND (IsBl = 1 OR LOWER(COALESCE(Platform, '')) = 'bldizi')
                    ORDER BY CreatedAt DESC
                    """;
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, userId.toString());
            for (Map<String, Object> row : rows) {
                Object ts = row.get("createdAt");
                if (ts instanceof java.sql.Timestamp timestamp) {
                    row.put("createdAt", timestamp.toInstant().toString());
                }
            }
            return rows;
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    private Map<String, Object> fetchDistributions(UUID userId, boolean canViewHistory, boolean canViewLists) {
        Map<String, Object> dist = new LinkedHashMap<>();
        if (!canViewHistory && !canViewLists) {
            dist.put("topGenres", Collections.emptyList());
            dist.put("topCountries", Collections.emptyList());
            return dist;
        }

        Map<String, Integer> genreCounts = new HashMap<>();
        Map<String, Integer> countryCounts = new HashMap<>();

        if (canViewHistory) {
            try {
                String genreHistorySql = """
                        SELECT C.Name AS name, COUNT(*) AS cnt
                        FROM BLDizi_UserWatchHistory H
                        LEFT JOIN Episode E ON H.ContentType = 'episode' AND H.ContentId = E.ID
                        LEFT JOIN MovieCategories MC ON H.ContentType = 'movie' AND MC.MovieID = H.ContentId
                        LEFT JOIN SeriesCategories SC ON (H.ContentType = 'series' AND SC.SeriesID = H.ContentId)
                                                      OR (H.ContentType = 'episode' AND SC.SeriesID = E.SeriesId)
                        JOIN Categories C ON C.ID = COALESCE(MC.CategoryID, SC.CategoryID)
                        WHERE H.UserID = ?
                        GROUP BY C.Name
                        """;
                for (Map<String, Object> r : jdbcTemplate.queryForList(genreHistorySql, userId)) {
                    String name = (String) r.get("name");
                    if (name != null && !name.isBlank()) {
                        genreCounts.merge(name.trim(), toInt(r.get("cnt")), Integer::sum);
                    }
                }
            } catch (Exception ignored) {}

            try {
                String countryHistorySql = """
                        SELECT COALESCE(M.Country, S.Country) AS country, COUNT(*) AS cnt
                        FROM BLDizi_UserWatchHistory H
                        LEFT JOIN Movie M ON H.ContentType = 'movie' AND H.ContentId = M.ID
                        LEFT JOIN Episode E ON H.ContentType = 'episode' AND H.ContentId = E.ID
                        LEFT JOIN Series S ON (H.ContentType = 'series' AND S.ID = H.ContentId)
                                           OR (H.ContentType = 'episode' AND S.ID = E.SeriesId)
                        WHERE H.UserID = ? AND COALESCE(M.Country, S.Country) IS NOT NULL AND COALESCE(M.Country, S.Country) != ''
                        GROUP BY COALESCE(M.Country, S.Country)
                        """;
                for (Map<String, Object> r : jdbcTemplate.queryForList(countryHistorySql, userId)) {
                    String code = (String) r.get("country");
                    if (code != null && !code.isBlank()) {
                        String mapped = mapCountryCodeToName(code);
                        countryCounts.merge(mapped, toInt(r.get("cnt")), Integer::sum);
                    }
                }
            } catch (Exception ignored) {}

            try {
                String genreStatusSql = """
                        SELECT C.Name AS name, COUNT(*) AS cnt
                        FROM BLDizi_UserWatchStatus W
                        LEFT JOIN Episode E ON W.ContentType = 'episode' AND W.ContentId = E.ID
                        LEFT JOIN MovieCategories MC ON W.ContentType = 'movie' AND MC.MovieID = W.ContentId
                        LEFT JOIN SeriesCategories SC ON (W.ContentType = 'series' AND SC.SeriesID = W.ContentId)
                                                      OR (W.ContentType = 'episode' AND SC.SeriesID = E.SeriesId)
                        JOIN Categories C ON C.ID = COALESCE(MC.CategoryID, SC.CategoryID)
                        WHERE W.UserId = ? AND W.Status IN ('WATCHING', 'COMPLETED')
                        GROUP BY C.Name
                        """;
                for (Map<String, Object> r : jdbcTemplate.queryForList(genreStatusSql, userId.toString())) {
                    String name = (String) r.get("name");
                    if (name != null && !name.isBlank()) {
                        genreCounts.merge(name.trim(), toInt(r.get("cnt")), Integer::sum);
                    }
                }
            } catch (Exception ignored) {}

            try {
                String countryStatusSql = """
                        SELECT COALESCE(M.Country, S.Country) AS country, COUNT(*) AS cnt
                        FROM BLDizi_UserWatchStatus W
                        LEFT JOIN Movie M ON W.ContentType = 'movie' AND W.ContentId = M.ID
                        LEFT JOIN Episode E ON W.ContentType = 'episode' AND W.ContentId = E.ID
                        LEFT JOIN Series S ON (W.ContentType = 'series' AND S.ID = W.ContentId)
                                           OR (W.ContentType = 'episode' AND S.ID = E.SeriesId)
                        WHERE W.UserId = ? AND W.Status IN ('WATCHING', 'COMPLETED')
                          AND COALESCE(M.Country, S.Country) IS NOT NULL AND COALESCE(M.Country, S.Country) != ''
                        GROUP BY COALESCE(M.Country, S.Country)
                        """;
                for (Map<String, Object> r : jdbcTemplate.queryForList(countryStatusSql, userId.toString())) {
                    String code = (String) r.get("country");
                    if (code != null && !code.isBlank()) {
                        String mapped = mapCountryCodeToName(code);
                        countryCounts.merge(mapped, toInt(r.get("cnt")), Integer::sum);
                    }
                }
            } catch (Exception ignored) {}
        }

        if (canViewLists) {
            try {
                String genreListsSql = """
                        SELECT C.Name AS name, COUNT(*) AS cnt
                        FROM BLDizi_UserListItems I
                        JOIN BLDizi_UserLists L ON I.ListID = L.ID
                        LEFT JOIN MovieCategories MC ON I.VideoType = 'movie' AND MC.MovieID = I.VideoID
                        LEFT JOIN SeriesCategories SC ON I.VideoType = 'series' AND SC.SeriesID = I.VideoID
                        JOIN Categories C ON C.ID = COALESCE(MC.CategoryID, SC.CategoryID)
                        WHERE L.UserID = ?
                        GROUP BY C.Name
                        """;
                for (Map<String, Object> r : jdbcTemplate.queryForList(genreListsSql, userId.toString())) {
                    String name = (String) r.get("name");
                    if (name != null && !name.isBlank()) {
                        genreCounts.merge(name.trim(), toInt(r.get("cnt")), Integer::sum);
                    }
                }
            } catch (Exception ignored) {}

            try {
                String countryListsSql = """
                        SELECT COALESCE(M.Country, S.Country, U.Country) AS country, COUNT(*) AS cnt
                        FROM BLDizi_UserListItems I
                        JOIN BLDizi_UserLists L ON I.ListID = L.ID
                        LEFT JOIN Movie M ON I.VideoType = 'movie' AND M.ID = I.VideoID
                        LEFT JOIN Series S ON I.VideoType = 'series' AND S.ID = I.VideoID
                        LEFT JOIN Upcoming U ON I.VideoType = 'upcoming' AND U.ID = I.VideoID
                        WHERE L.UserID = ? AND COALESCE(M.Country, S.Country, U.Country) IS NOT NULL AND COALESCE(M.Country, S.Country, U.Country) != ''
                        GROUP BY COALESCE(M.Country, S.Country, U.Country)
                        """;
                for (Map<String, Object> r : jdbcTemplate.queryForList(countryListsSql, userId.toString())) {
                    String code = (String) r.get("country");
                    if (code != null && !code.isBlank()) {
                        String mapped = mapCountryCodeToName(code);
                        countryCounts.merge(mapped, toInt(r.get("cnt")), Integer::sum);
                    }
                }
            } catch (Exception ignored) {}
        }

        dist.put("topGenres", buildTopPercentages(genreCounts, 5));
        dist.put("topCountries", buildTopPercentages(countryCounts, 5));
        return dist;
    }

    private List<Map<String, Object>> buildTopPercentages(Map<String, Integer> counts, int limit) {
        if (counts.isEmpty()) return Collections.emptyList();
        int total = counts.values().stream().mapToInt(Integer::intValue).sum();
        if (total <= 0) return Collections.emptyList();

        return counts.entrySet().stream()
                .sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
                .limit(limit)
                .map(entry -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("label", entry.getKey());
                    item.put("count", entry.getValue());
                    item.put("percent", Math.max(4, Math.round((entry.getValue() * 100.0f) / total)));
                    return item;
                })
                .toList();
    }

    private String mapCountryCodeToName(String code) {
        if (code == null) return "Diğer";
        String lower = code.trim().toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "kr", "kor" -> "Güney Kore";
            case "jp", "jpn" -> "Japonya";
            case "cn", "chn" -> "Çin";
            case "th", "tha" -> "Tayland";
            case "tw", "twn" -> "Tayvan";
            case "ph", "phl" -> "Filipinler";
            case "id", "idn" -> "Endonezya";
            case "my", "mys" -> "Malezya";
            case "sg", "sgp" -> "Singapur";
            case "pl", "pol" -> "Polonya";
            case "us", "usa" -> "ABD";
            case "ca", "can" -> "Kanada";
            case "au", "aus" -> "Avustralya";
            case "pt", "prt" -> "Portekiz";
            default -> code.toUpperCase(Locale.ROOT);
        };
    }

    private int toInt(Object val) {
        if (val instanceof Number n) return n.intValue();
        return 0;
    }
}
