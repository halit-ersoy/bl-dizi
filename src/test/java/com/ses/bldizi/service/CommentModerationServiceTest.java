package com.ses.bldizi.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CommentModerationServiceTest {

    private JdbcTemplate jdbcTemplate;
    private BadgeService badgeService;
    private NotificationService notificationService;
    private SimpMessagingTemplate messagingTemplate;
    private WebPushService webPushService;
    private RestTemplate restTemplate;
    private CommentModerationService service;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        badgeService = mock(BadgeService.class);
        notificationService = mock(NotificationService.class);
        messagingTemplate = mock(SimpMessagingTemplate.class);
        webPushService = mock(WebPushService.class);
        restTemplate = mock(RestTemplate.class);
        service = new CommentModerationService(
                jdbcTemplate, badgeService, notificationService, messagingTemplate, webPushService, restTemplate);
        ReflectionTestUtils.setField(service, "apiKey", "test-key");
        ReflectionTestUtils.setField(service, "model", "gemini-3.5-flash-lite");
    }

    @Test
    void preFilterCatchesSpamProfanityAndAllowsNaturalOrAdminInquiryIntoAiQueue() {
        UUID userId = UUID.randomUUID();
        when(jdbcTemplate.queryForObject(contains("SELECT Role FROM Person"), eq(String.class), eq(userId.toString())))
                .thenReturn("USER");
        when(jdbcTemplate.queryForObject(contains("CreatedAt >= DATEADD(SECOND, -60"), eq(Integer.class), eq(userId.toString())))
                .thenReturn(0);
        when(jdbcTemplate.queryForObject(contains("CreatedAt >= DATEADD(MINUTE, -10"), eq(Integer.class), eq(userId.toString()), anyString()))
                .thenReturn(0);

        CommentModerationService.PreFilterResult spam = service.evaluatePreFilter(userId, "Kanalima gel t.me/testkanal");
        assertFalse(spam.approved());
        assertEquals("SPAM_OR_AD", spam.reason());

        CommentModerationService.PreFilterResult profanity = service.evaluatePreFilter(userId, "sacma sapan a.m.k dizisi");
        assertFalse(profanity.approved());
        assertEquals("PROFANITY_OR_TOXIC", profanity.reason());

        CommentModerationService.PreFilterResult okForAi = service.evaluatePreFilter(userId, "Yeni bolum ne zaman gelecek admin?");
        assertFalse(okForAi.approved());
        assertEquals("PENDING_AI", okForAi.status());
    }

    @Test
    void batchModerationRoutesNormalAndHoldCategoriesCorrectly() {
        UUID cNormal = UUID.randomUUID();
        UUID cSpoiler = UUID.randomUUID();
        UUID uNormal = UUID.randomUUID();
        UUID uSpoiler = UUID.randomUUID();

        when(jdbcTemplate.update(contains("SET ModerationStatus = 'PENDING_AI'"))).thenReturn(0);
        when(jdbcTemplate.update(contains("UPDATE TOP (10) Comments"), anyString())).thenReturn(2);
        when(jdbcTemplate.queryForList(contains("WHERE c.ModerationStatus = ?"), anyString()))
                .thenReturn(List.of(
                        row(cNormal, uNormal, "Cok tatli bir cift olmussunuz", false, 1),
                        row(cSpoiler, uSpoiler, "Son bolumde basrol kazada oluyor!", false, 0)
                ));

        String geminiJson = """
                {
                  "candidates": [{
                    "content": {
                      "parts": [{
                        "text": "[{\\"id\\":\\"%s\\",\\"action\\":\\"APPROVE\\",\\"category\\":\\"NORMAL\\",\\"confidence\\":0.95,\\"reason\\":\\"Dogal izleyici yorumu.\\"},{\\"id\\":\\"%s\\",\\"action\\":\\"HOLD\\",\\"category\\":\\"UNMARKED_SPOILER\\",\\"confidence\\":0.93,\\"reason\\":\\"Spoiler etiketi olmadan final olayini acikliyor.\\"}]"
                      }]
                    }
                  }]
                }
                """.formatted(cNormal, cSpoiler);

        when(restTemplate.postForObject(contains("gemini-3.5-flash-lite:generateContent"), any(), eq(String.class)))
                .thenReturn(geminiJson);

        int processed = service.processPendingAiBatch();
        assertEquals(2, processed);

        verify(jdbcTemplate).update(contains("ModerationStatus = 'AUTO_APPROVED'"), anyString(), eq(0.95), eq(cNormal.toString()));
        verify(badgeService).evaluateUserBadges(uNormal);
        verify(jdbcTemplate).update(contains("ModerationStatus = 'PENDING_REVIEW'"), eq("UNMARKED_SPOILER"), anyString(), eq(0.93), eq(cSpoiler.toString()));
    }

    @Test
    void batchModerationHandlesApiFailureWithFailSafeHold() {
        UUID cId = UUID.randomUUID();
        UUID uId = UUID.randomUUID();

        when(jdbcTemplate.update(contains("SET ModerationStatus = 'PENDING_AI'"))).thenReturn(0);
        when(jdbcTemplate.update(contains("UPDATE TOP (10) Comments"), anyString())).thenReturn(1);
        when(jdbcTemplate.queryForList(contains("WHERE c.ModerationStatus = ?"), anyString()))
                .thenReturn(List.of(row(cId, uId, "Harika dizi", false, 0)));
        when(restTemplate.postForObject(contains("gemini-3.5-flash-lite:generateContent"), any(), eq(String.class)))
                .thenThrow(new RuntimeException("Quota exceeded"));

        int processed = service.processPendingAiBatch();
        assertEquals(1, processed);

        verify(jdbcTemplate).update(contains("ModerationStatus = 'PENDING_REVIEW'"), eq("FAIL_SAFE"), anyString(), isNull(), eq(cId.toString()));
    }

    @Test
    void batchModerationRetriesTransientErrorAndIncludesRelaxedSafetySettings() {
        UUID cId = UUID.randomUUID();
        UUID uId = UUID.randomUUID();

        when(jdbcTemplate.update(contains("SET ModerationStatus = 'PENDING_AI'"))).thenReturn(0);
        when(jdbcTemplate.update(contains("UPDATE TOP (10) Comments"), anyString())).thenReturn(1);
        when(jdbcTemplate.queryForList(contains("WHERE c.ModerationStatus = ?"), anyString()))
                .thenReturn(List.of(row(cId, uId, "Harika sahneydi!", false, 0)));

        String okResponse = """
                {
                  "candidates": [{
                    "content": {
                      "parts": [{
                        "text": "{\\"id\\":\\"%s\\",\\"action\\":\\"APPROVE\\",\\"category\\":\\"NORMAL\\",\\"confidence\\":0.94,\\"reason\\":\\"Dogal yorum.\\"}"
                      }]
                    }
                  }]
                }
                """.formatted(cId);

        when(restTemplate.postForObject(contains("gemini-3.5-flash-lite:generateContent"), any(), eq(String.class)))
                .thenThrow(new RuntimeException("Temporary 503"))
                .thenReturn(okResponse);

        int processed = service.processPendingAiBatch();
        assertEquals(1, processed);

        verify(restTemplate, times(2)).postForObject(
                contains("gemini-3.5-flash-lite:generateContent"),
                argThat(req -> req != null && req.toString().contains("BLOCK_NONE")),
                eq(String.class));
        verify(jdbcTemplate).update(contains("ModerationStatus = 'AUTO_APPROVED'"), anyString(), eq(0.94), eq(cId.toString()));
    }

    @Test
    void pendingBldReplyNotificationDispatchesOnlyBldChannels() {
        UUID replyId = UUID.randomUUID();
        UUID replierId = UUID.randomUUID();
        UUID contentId = UUID.randomUUID();
        UUID parentId = UUID.randomUUID();
        UUID parentAuthorId = UUID.randomUUID();

        Map<String, Object> pendingRow = new HashMap<>();
        pendingRow.put("ID", replyId.toString());
        pendingRow.put("UserId", replierId.toString());
        pendingRow.put("ContentId", contentId.toString());
        pendingRow.put("Nickname", "Stayberry");
        pendingRow.put("Text", "Yeni bölüm akşam yayında!");
        pendingRow.put("Spoiler", false);
        pendingRow.put("ParentId", parentId.toString());

        Map<String, Object> parentMeta = new HashMap<>();
        parentMeta.put("ParentAuthorId", parentAuthorId.toString());
        parentMeta.put("ParentAuthorNickname", "blUyesi");
        parentMeta.put("ContentName", "BL Seri 1. Sezon 2. Bölüm");
        parentMeta.put("ContentSlug", "bl-seri-1-2");

        when(jdbcTemplate.queryForList(contains("WHERE c.BldNotifyPending = 1"))).thenReturn(List.of(pendingRow));
        when(jdbcTemplate.update(contains("SET BldNotifyPending = 0"), eq(replyId.toString()))).thenReturn(1);
        when(jdbcTemplate.queryForMap(contains("FROM Comments c"), any(), any(), any(), any(), any(),
                eq(parentId.toString()), any(), any(), any(), any(), any())).thenReturn(parentMeta);

        int count = service.processPendingBldReplyNotifications();
        assertEquals(1, count);

        verify(notificationService, never()).createNotification(any(), any(), any(), any(), any(), any());
        verify(messagingTemplate).convertAndSend(eq("/topic/notifications/blUyesi"), any(Map.class));
        verify(webPushService).sendPushAsync(eq("blUyesi"), eq("Stayberry yorumunuza yanıt verdi"),
                contains("Yeni bölüm akşam yayında!"), eq("/bl-seri-1-2#comments"), anyString());
    }

    private Map<String, Object> row(UUID id, UUID userId, String text, boolean spoiler, int approvedCount) {
        Map<String, Object> m = new HashMap<>();
        m.put("ID", id.toString());
        m.put("UserId", userId.toString());
        m.put("ContentId", UUID.randomUUID().toString());
        m.put("Nickname", "user_" + approvedCount);
        m.put("Text", text);
        m.put("Spoiler", spoiler);
        m.put("ParentId", null);
        m.put("ApprovedCount", approvedCount);
        return m;
    }
}
