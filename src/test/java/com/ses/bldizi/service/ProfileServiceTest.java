package com.ses.bldizi.service;

import com.ses.bldizi.model.Person;
import com.ses.bldizi.repository.BadgeRepository;
import com.ses.bldizi.repository.MessageRepository;
import com.ses.bldizi.repository.PersonRepository;
import com.ses.bldizi.repository.WatchHistoryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ProfileServiceTest {

    private PersonRepository personRepository;
    private WatchHistoryRepository watchHistoryRepository;
    private MessageRepository messageRepository;
    private BadgeRepository badgeRepository;
    private BadgeService badgeService;
    private JdbcTemplate jdbcTemplate;
    private ProfileService profileService;

    @BeforeEach
    void setUp() {
        personRepository = mock(PersonRepository.class);
        watchHistoryRepository = mock(WatchHistoryRepository.class);
        messageRepository = mock(MessageRepository.class);
        badgeRepository = mock(BadgeRepository.class);
        badgeService = mock(BadgeService.class);
        jdbcTemplate = mock(JdbcTemplate.class);
        profileService = new ProfileService(personRepository, watchHistoryRepository, messageRepository, badgeRepository, badgeService, jdbcTemplate);
    }

    @Test
    void returns401WhenViewingOwnProfileWithoutAuthCookie() {
        when(personRepository.findUserIdByCookie(null)).thenReturn(null);

        Map<String, Object> result = profileService.buildProfileData(null, null);

        assertEquals(401, result.get("status"));
    }

    @Test
    void returns404WhenVisitingBannedOrUnknownUser() {
        when(personRepository.findUserIdByCookie(null)).thenReturn(null);
        when(personRepository.findByNickname("yok")).thenReturn(Optional.empty());

        Map<String, Object> missingResult = profileService.buildProfileData("yok", null);
        assertEquals(404, missingResult.get("status"));

        Person banned = new Person();
        banned.setId(UUID.randomUUID());
        banned.setNickname("banli");
        banned.setBanned(true);
        when(personRepository.findByNickname("banli")).thenReturn(Optional.of(banned));

        Map<String, Object> bannedResult = profileService.buildProfileData("banli", null);
        assertEquals(404, bannedResult.get("status"));

        Person deleted = new Person();
        deleted.setId(UUID.randomUUID());
        deleted.setNickname("silinmis");
        deleted.setDeleted(true);
        when(personRepository.findByNickname("silinmis")).thenReturn(Optional.of(deleted));

        Map<String, Object> deletedResult = profileService.buildProfileData("silinmis", null);
        assertEquals(404, deletedResult.get("status"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void enforcesPrivacySettingsForVisitorsWhileExposingFutureBadgeHook() {
        UUID ownerId = UUID.randomUUID();
        UUID viewerId = UUID.randomUUID();

        Person owner = new Person();
        owner.setId(ownerId);
        owner.setNickname("sehun");
        owner.setName("Oh");
        owner.setSurname("Sehun");
        owner.setRole("USER");
        owner.setVerified(true);
        owner.setBio("BL Dizi sever");
        owner.setCreatedAt(Instant.parse("2025-01-15T10:00:00Z"));
        owner.setShowWatchHistory(false);
        owner.setShowLists(false);
        owner.setShowComments(true);
        owner.setShowRequests(false);

        when(personRepository.findUserIdByCookie("viewer-cookie")).thenReturn(viewerId);
        when(personRepository.findByNickname("sehun")).thenReturn(Optional.of(owner));
        when(messageRepository.isBlockedByMe(viewerId, ownerId)).thenReturn(false);
        when(messageRepository.isBlockedByMe(ownerId, viewerId)).thenReturn(false);
        when(jdbcTemplate.queryForMap(contains("FROM Comments"), eq(ownerId.toString()), eq(0)))
                .thenReturn(Map.of("commentsCount", 3, "totalLikes", 12));
        when(jdbcTemplate.queryForList(contains("FROM Comments"), eq(ownerId.toString()), eq(0)))
                .thenReturn(Collections.emptyList());

        when(badgeService.getBadgesForProfile(ownerId)).thenReturn(Map.of("unlockedCount", 2, "totalCount", 37));

        Map<String, Object> res = profileService.buildProfileData("sehun", "viewer-cookie");

        assertEquals(200, res.get("status"));
        Map<String, Object> profile = (Map<String, Object>) res.get("profile");
        assertEquals(false, profile.get("isOwnProfile"));
        assertEquals(true, profile.get("isAuthenticated"));
        assertEquals("sehun", profile.get("nickname"));

        Map<String, Object> achievementMeta = (Map<String, Object>) profile.get("achievementMeta");
        assertNotNull(achievementMeta);
        assertEquals(true, achievementMeta.get("enabled"));

        Map<String, Object> visibility = (Map<String, Object>) res.get("visibility");
        assertEquals(false, visibility.get("historyVisible"));
        assertEquals(false, visibility.get("listsVisible"));
        assertEquals(true, visibility.get("commentsVisible"));
        assertEquals(false, visibility.get("requestsVisible"));

        Map<String, Object> stats = (Map<String, Object>) res.get("stats");
        assertNull(stats.get("watchedCount"));
        assertNull(stats.get("listsCount"));
        assertNull(stats.get("requestsCount"));
        assertEquals(3, stats.get("commentsCount"));
        assertEquals(12, stats.get("totalLikesReceived"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void hidesEntireProfileFromVisitorsWhenProfileIsPrivate() {
        UUID ownerId = UUID.randomUUID();
        UUID viewerId = UUID.randomUUID();

        Person owner = new Person();
        owner.setId(ownerId);
        owner.setNickname("gizliuye");
        owner.setName("Gizli");
        owner.setSurname("Üye");
        owner.setBio("Gizli biyografi");
        owner.setProfilePublic(false);
        owner.setShowWatchHistory(true);
        owner.setShowLists(true);
        owner.setShowComments(true);
        owner.setShowRequests(true);

        when(personRepository.findUserIdByCookie("viewer-cookie")).thenReturn(viewerId);
        when(personRepository.findByNickname("gizliuye")).thenReturn(Optional.of(owner));

        Map<String, Object> res = profileService.buildProfileData("gizliuye", "viewer-cookie");

        assertEquals(200, res.get("status"));
        Map<String, Object> profile = (Map<String, Object>) res.get("profile");
        assertEquals("", profile.get("bio"));
        assertEquals(false, profile.get("isProfilePublic"));

        Map<String, Object> visibility = (Map<String, Object>) res.get("visibility");
        assertEquals(false, visibility.get("profileVisible"));
        assertEquals(false, visibility.get("historyVisible"));
        assertEquals(false, visibility.get("listsVisible"));
        assertEquals(false, visibility.get("commentsVisible"));
        assertEquals(false, visibility.get("requestsVisible"));

        Map<String, Object> stats = (Map<String, Object>) res.get("stats");
        assertNull(stats.get("watchedCount"));
        assertNull(stats.get("commentsCount"));
        assertNull(stats.get("listsCount"));
        assertNull(stats.get("requestsCount"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void returnsWatchStatusesAndCountsOnlyWhenHistoryIsVisible() {
        UUID ownerId = UUID.randomUUID();
        UUID viewerId = UUID.randomUUID();

        Person owner = new Person();
        owner.setId(ownerId);
        owner.setNickname("dizi_kurdu");
        owner.setShowWatchHistory(true);
        owner.setShowLists(false);
        owner.setShowComments(false);
        owner.setShowRequests(false);

        when(personRepository.findUserIdByCookie("viewer-cookie")).thenReturn(viewerId);
        when(personRepository.findByNickname("dizi_kurdu")).thenReturn(Optional.of(owner));
        when(badgeRepository.getUserWatchStatuses(ownerId)).thenReturn(List.of(
                Map.of("contentId", UUID.randomUUID().toString(), "contentType", "series", "status", "WATCHING", "title", "A"),
                Map.of("contentId", UUID.randomUUID().toString(), "contentType", "series", "status", "COMPLETED", "title", "B"),
                Map.of("contentId", UUID.randomUUID().toString(), "contentType", "series", "status", "COMPLETED", "title", "C")
        ));

        Map<String, Object> visibleRes = profileService.buildProfileData("dizi_kurdu", "viewer-cookie");
        List<Map<String, Object>> statuses = (List<Map<String, Object>>) visibleRes.get("watchStatuses");
        Map<String, Integer> counts = (Map<String, Integer>) visibleRes.get("watchStatusCounts");

        assertEquals(3, statuses.size());
        assertEquals(1, counts.get("watching"));
        assertEquals(2, counts.get("completed"));
        assertFalse(counts.containsKey("dropped"));

        owner.setShowWatchHistory(false);
        Map<String, Object> hiddenRes = profileService.buildProfileData("dizi_kurdu", "viewer-cookie");
        assertTrue(((List<?>) hiddenRes.get("watchStatuses")).isEmpty());
    }

    @Test
    @SuppressWarnings("unchecked")
    void returnsAllCollectionItemsBeyondEightWhenListsVisible() {
        UUID ownerId = UUID.randomUUID();
        UUID viewerId = UUID.randomUUID();
        UUID listId = UUID.randomUUID();

        Person owner = new Person();
        owner.setId(ownerId);
        owner.setNickname("koleksiyoncu");
        owner.setShowWatchHistory(false);
        owner.setShowLists(true);
        owner.setShowComments(false);
        owner.setShowRequests(false);

        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            Map<String, Object> r = new HashMap<>();
            r.put("ListID", listId.toString());
            r.put("ListName", "İzlediklerim");
            r.put("CreatedAt", java.sql.Timestamp.from(Instant.now()));
            r.put("VideoID", UUID.randomUUID().toString());
            r.put("VideoType", "series");
            r.put("AddedAt", java.sql.Timestamp.from(Instant.now()));
            r.put("VideoName", "Dizi " + i);
            r.put("Year", 2025);
            r.put("Slug", "dizi-" + i);
            rows.add(r);
        }

        when(personRepository.findUserIdByCookie("viewer-cookie")).thenReturn(viewerId);
        when(personRepository.findByNickname("koleksiyoncu")).thenReturn(Optional.of(owner));
        when(jdbcTemplate.queryForList(contains("FROM BLDizi_UserLists"), eq(ownerId.toString()))).thenReturn(rows);

        Map<String, Object> res = profileService.buildProfileData("koleksiyoncu", "viewer-cookie");
        List<Map<String, Object>> lists = (List<Map<String, Object>>) res.get("lists");

        assertEquals(1, lists.size());
        assertEquals(12, lists.get(0).get("itemCount"));
        List<Map<String, Object>> items = (List<Map<String, Object>>) lists.get(0).get("items");
        assertEquals(12, items.size());
    }
}
