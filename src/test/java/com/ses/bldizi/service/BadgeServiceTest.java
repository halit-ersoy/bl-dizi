package com.ses.bldizi.service;

import com.ses.bldizi.model.BadgeDefinition;
import com.ses.bldizi.model.Person;
import com.ses.bldizi.repository.BadgeRepository;
import com.ses.bldizi.repository.PersonRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class BadgeServiceTest {

    private BadgeRepository badgeRepository;
    private PersonRepository personRepository;
    private JdbcTemplate jdbcTemplate;
    private BadgeService badgeService;

    @BeforeEach
    void setUp() {
        badgeRepository = mock(BadgeRepository.class);
        personRepository = mock(PersonRepository.class);
        jdbcTemplate = mock(JdbcTemplate.class);
        badgeService = new BadgeService(badgeRepository, personRepository, jdbcTemplate);
    }

    @Test
    void catalogContainsAll43UniqueBadges() {
        assertEquals(43, BadgeCatalog.ALL_BADGES.size());
        Set<String> uniqueCodes = new HashSet<>();
        for (BadgeDefinition b : BadgeCatalog.ALL_BADGES) {
            assertTrue(uniqueCodes.add(b.code()), "Duplicate badge code: " + b.code());
            assertNotNull(b.name());
            assertNotNull(b.description());
            assertTrue(b.maxTier() >= 1);
        }
        assertFalse(uniqueCodes.contains("legend_contributor"));
        assertFalse(uniqueCodes.contains("too_many_favorites"));
        assertFalse(uniqueCodes.contains("died_of_curiosity"));
        assertFalse(uniqueCodes.contains("badge_master"));
    }

    @Test
    void evaluatesAndUnlocksBadgesBasedOnUserMetrics() {
        UUID userId = UUID.randomUUID();
        Person person = new Person();
        person.setId(userId);
        person.setNickname("bl_fan");
        person.setCreatedAt(Instant.now().minus(400, ChronoUnit.DAYS));

        when(personRepository.findById(userId)).thenReturn(Optional.of(person));
        when(badgeRepository.getUnlockedBadgeCodes(userId)).thenReturn(new HashSet<>());
        when(badgeRepository.getUnlockedBadgeTiers(userId)).thenReturn(new HashMap<>());
        when(badgeRepository.unlockBadge(eq(userId), anyString())).thenReturn(true);
        when(badgeRepository.unlockBadgeTier(eq(userId), anyString(), anyInt())).thenReturn(true);

        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(150);
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), any())).thenReturn(150);

        List<String> unlocked = badgeService.evaluateUserBadges(userId);

        assertTrue(unlocked.contains("first_step"));
        assertTrue(unlocked.contains("veteran_member"));
        assertTrue(unlocked.contains("comment_master"));
        assertTrue(unlocked.contains("beloved_member"));
        assertTrue(unlocked.contains("heart_hunter"));
        assertTrue(unlocked.contains("collector"));
        assertTrue(unlocked.contains("series_finisher"));
        verify(badgeRepository, atLeastOnce()).unlockBadgeTier(eq(userId), eq("comment_master"), eq(2));
        verify(badgeRepository, atLeastOnce()).unlockBadgeTier(eq(userId), eq("heart_hunter"), eq(3));
    }

    @Test
    void cipherSolverRejectsWrongAnswersAndUnlocksCorrectAnswer() {
        UUID userId = UUID.randomUUID();
        when(personRepository.findById(userId)).thenReturn(Optional.empty());
        when(badgeRepository.getUnlockedBadgeCodes(userId)).thenReturn(new HashSet<>());
        when(badgeRepository.getUnnotifiedBadges(userId)).thenReturn(Collections.emptyList());

        Map<String, Object> wrong = badgeService.solveCipher(userId, "yanlis");
        assertEquals(false, wrong.get("success"));

        Map<String, Object> right = badgeService.solveCipher(userId, "BL Dizi");
        assertEquals(true, right.get("success"));
        verify(badgeRepository).recordUniqueEvent(userId, "CIPHER_SOLVER", "BLDIZI");
        verify(badgeRepository).recordUniqueEvent(userId, "TREASURE_TASK_2", "cipher");
    }

    @Test
    @SuppressWarnings("unchecked")
    void enforcesBadgeRequirementsForAvatarFramesAndTitles() {
        UUID userId = UUID.randomUUID();
        when(personRepository.findById(userId)).thenReturn(Optional.empty());
        when(badgeRepository.getUnlockedBadgeTiers(userId)).thenReturn(new HashMap<>(Map.of("first_step", 1)));
        when(badgeRepository.getUnlockedBadgeCodes(userId)).thenReturn(new HashSet<>(Set.of("first_step")));

        assertThrows(IllegalStateException.class,
                () -> badgeService.updateUserCosmetics(userId, "neon_rookie", null));
        assertThrows(IllegalStateException.class,
                () -> badgeService.updateUserCosmetics(userId, "gold_collector", null));

        when(badgeRepository.getUnlockedBadgeTiers(userId)).thenReturn(new HashMap<>(Map.of(
                "first_step", 1,
                "episode_hunter", 1
        )));
        when(badgeRepository.getUnlockedBadgeCodes(userId)).thenReturn(new HashSet<>(Set.of("first_step", "episode_hunter")));

        Map<String, Object> updated = badgeService.updateUserCosmetics(userId, "neon_rookie", "title_newcomer");
        assertEquals("neon_rookie", updated.get("activeFrame"));
        Map<String, Object> unlocks = (Map<String, Object>) updated.get("featureUnlocks");
        assertNotNull(unlocks.get("customFrameColorXp"));
        verify(personRepository).updateCosmetics(userId, "neon_rookie", "title_newcomer");
    }

    @Test
    @SuppressWarnings("unchecked")
    void leavesShowcaseEmptyWhenUserHasNoneSelected() {
        UUID userId = UUID.randomUUID();
        when(personRepository.findById(userId)).thenReturn(Optional.empty());
        when(badgeRepository.getUnlockedBadgeCodes(userId)).thenReturn(new HashSet<>(Set.of("first_step")));
        when(badgeRepository.getUserBadgesRaw(userId)).thenReturn(List.of(
                Map.of("BadgeCode", "first_step", "IsShowcased", false)
        ));

        Map<String, Object> profileBadges = badgeService.getBadgesForProfile(userId);
        List<Map<String, Object>> showcased = (List<Map<String, Object>>) profileBadges.get("showcased");
        assertNotNull(showcased);
        assertTrue(showcased.isEmpty(), "Showcase must remain empty when user has not selected any badges");
    }

    @Test
    void dropperBadgeUsesWatchHistoryDropCalculation() {
        UUID userId = UUID.randomUUID();
        Person person = new Person();
        person.setId(userId);
        person.setCreatedAt(Instant.now().minus(10, ChronoUnit.DAYS));

        when(personRepository.findById(userId)).thenReturn(Optional.of(person));
        when(badgeRepository.getUnlockedBadgeCodes(userId)).thenReturn(new HashSet<>());
        when(badgeRepository.getUnlockedBadgeTiers(userId)).thenReturn(new HashMap<>());
        when(badgeRepository.unlockBadge(eq(userId), anyString())).thenReturn(true);
        when(badgeRepository.unlockBadgeTier(eq(userId), anyString(), anyInt())).thenReturn(true);
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(0);
        when(jdbcTemplate.queryForObject(contains("HAVING COUNT(DISTINCT E.ID)"), eq(Integer.class), eq(userId.toString())))
                .thenReturn(11);

        List<String> unlocked = badgeService.evaluateUserBadges(userId);

        assertTrue(unlocked.contains("dropper"));
    }

    @Test
    void revokedBadgeCodeSuppressesAutoUnlock() {
        UUID userId = UUID.randomUUID();
        Person person = new Person();
        person.setId(userId);
        person.setCreatedAt(Instant.now());

        when(personRepository.findById(userId)).thenReturn(Optional.of(person));
        when(badgeRepository.getUnlockedBadgeCodes(userId)).thenReturn(new HashSet<>());
        when(badgeRepository.getRevokedBadgeCodes(userId)).thenReturn(new HashSet<>(Set.of("first_step")));
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(0);

        List<String> unlocked = badgeService.evaluateUserBadges(userId);
        assertFalse(unlocked.contains("first_step"), "Revoked badge should not auto-unlock");
    }

    @Test
    @SuppressWarnings("unchecked")
    void calculatesTieredXpRankAndExtendedCosmeticGating() {
        UUID userId = UUID.randomUUID();
        Person person = new Person();
        person.setId(userId);
        person.setNickname("bl_collector");
        when(personRepository.findById(userId)).thenReturn(Optional.of(person));

        Map<String, Integer> lowTiers = new HashMap<>(Map.of("first_step", 1));
        when(badgeRepository.getUnlockedBadgeTiers(userId)).thenReturn(lowTiers);
        when(badgeRepository.getUnlockedBadgeCodes(userId)).thenReturn(lowTiers.keySet());

        assertThrows(IllegalStateException.class,
                () -> badgeService.updateUserCosmetics(
                        userId, null, null, "#ff00aa",
                        null, null, null, null, null));

        // Even Sv.1 of loyal_member / comment_master / collector should still block custom colors
        Map<String, Integer> midTiers = new HashMap<>(Map.of(
                "first_step", 1,
                "loyal_member", 1,
                "comment_master", 1,
                "collector", 1
        ));
        when(badgeRepository.getUnlockedBadgeTiers(userId)).thenReturn(midTiers);
        when(badgeRepository.getUnlockedBadgeCodes(userId)).thenReturn(midTiers.keySet());
        assertThrows(IllegalStateException.class,
                () -> badgeService.updateUserCosmetics(
                        userId, null, null, "#ff00aa",
                        null, null, null, null, null));
        assertThrows(IllegalStateException.class,
                () -> badgeService.updateUserCosmetics(
                        userId, null, null, null,
                        null, null, null, "#ff00aa", null));
        assertThrows(IllegalStateException.class,
                () -> badgeService.updateUserCosmetics(
                        userId, null, null, null,
                        "custom_gradient", "#112233", "#445566", null, null));

        Map<String, Integer> highTiers = new HashMap<>(Map.of(
                "first_step", 1,
                "loyal_member", 3,
                "comment_master", 3,
                "beloved_member", 3,
                "heart_hunter", 3,
                "episode_hunter", 3,
                "content_explorer", 3,
                "collector", 3
        ));
        List<Map<String, Object>> rawHighRows = new ArrayList<>();
        highTiers.forEach((code, tier) -> rawHighRows.add(
                Map.of("BadgeCode", code, "CurrentTier", tier, "IsShowcased", false)
        ));
        when(badgeRepository.getUnlockedBadgeTiers(userId)).thenReturn(highTiers);
        when(badgeRepository.getUnlockedBadgeCodes(userId)).thenReturn(highTiers.keySet());
        when(badgeRepository.getUserBadgesRaw(userId)).thenReturn(rawHighRows);

        Map<String, Object> profileData = badgeService.getBadgesForProfile(userId);
        assertTrue(((Number) profileData.get("level")).intValue() >= 7);
        assertTrue(((Number) profileData.get("xp")).intValue() > 0);

        Map<String, Object> updated = badgeService.updateUserCosmetics(
                userId,
                "custom_ring",
                "title_newcomer",
                "#FF33AA",
                "custom_gradient",
                "#112233",
                "#445566",
                "#AABBCC",
                "#00FFCC"
        );
        Map<String, Object> rank = (Map<String, Object>) updated.get("rank");
        assertNotNull(rank);
        assertTrue(((Number) rank.get("level")).intValue() >= 7);
        assertEquals("custom_ring", updated.get("activeFrame"));
        assertEquals("#ff33aa", updated.get("frameColor"));
        assertEquals("custom_gradient", updated.get("activeBannerTheme"));
        assertEquals("#112233", updated.get("bannerColor1"));
        assertEquals("#445566", updated.get("bannerColor2"));
        assertEquals("#aabbcc", updated.get("nickColor"));
        assertEquals("#00ffcc", updated.get("nickGlow"));
        verify(personRepository).updateCosmetics(
                userId, "custom_ring", "title_newcomer", "#ff33aa",
                "custom_gradient", "#112233", "#445566", "#aabbcc", "#00ffcc");
    }
}
