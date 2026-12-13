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
    void catalogContainsAll37UniqueBadges() {
        assertEquals(37, BadgeCatalog.ALL_BADGES.size());
        Set<String> uniqueCodes = new HashSet<>();
        for (BadgeDefinition b : BadgeCatalog.ALL_BADGES) {
            assertTrue(uniqueCodes.add(b.code()), "Duplicate badge code: " + b.code());
            assertNotNull(b.name());
            assertNotNull(b.description());
        }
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
        when(badgeRepository.unlockBadge(eq(userId), anyString())).thenReturn(true);

        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(150);
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), any())).thenReturn(150);

        List<String> unlocked = badgeService.evaluateUserBadges(userId);

        assertTrue(unlocked.contains("first_step"));
        assertTrue(unlocked.contains("veteran_member"));
        assertTrue(unlocked.contains("comment_master"));
        assertTrue(unlocked.contains("beloved_member"));
        assertTrue(unlocked.contains("heart_hunter"));
        assertTrue(unlocked.contains("collector"));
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
    void enforcesBadgeRequirementsForAvatarFramesAndTitles() {
        UUID userId = UUID.randomUUID();
        when(personRepository.findById(userId)).thenReturn(Optional.empty());
        when(badgeRepository.getUnlockedBadgeCodes(userId)).thenReturn(new HashSet<>(Set.of("first_step")));

        assertThrows(IllegalStateException.class,
                () -> badgeService.updateUserCosmetics(userId, "gold_collector", null));

        Map<String, Object> updated = badgeService.updateUserCosmetics(userId, "neon_rookie", "title_newcomer");
        assertEquals("neon_rookie", updated.get("activeFrame"));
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
        when(badgeRepository.unlockBadge(eq(userId), anyString())).thenReturn(true);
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
}
