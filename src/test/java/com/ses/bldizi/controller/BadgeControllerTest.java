package com.ses.bldizi.controller;

import com.ses.bldizi.model.CommentViewModel;
import com.ses.bldizi.model.Person;
import com.ses.bldizi.repository.BadgeRepository;
import com.ses.bldizi.repository.CommentRepository;
import com.ses.bldizi.repository.PersonRepository;
import com.ses.bldizi.service.BadgeService;
import com.ses.bldizi.service.NotificationService;
import com.ses.bldizi.service.WebPushService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.*;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class BadgeControllerTest {

    private BadgeService badgeService;
    private BadgeRepository badgeRepository;
    private PersonRepository personRepository;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        badgeService = mock(BadgeService.class);
        badgeRepository = mock(BadgeRepository.class);
        personRepository = mock(PersonRepository.class);
        BadgeController controller = new BadgeController(badgeService, badgeRepository, personRepository);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void servesSecretDoorAndTriggersBadgeForLoggedUser() throws Exception {
        UUID userId = UUID.randomUUID();
        when(personRepository.findUserIdByCookie("valid")).thenReturn(userId);

        mockMvc.perform(get("/gizli-kapi").cookie(new jakarta.servlet.http.Cookie("wdiAuth", "valid")))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML));

        verify(badgeService).triggerSecretDoor(userId);
    }

    @Test
    void ratesSeriesAndTriggersEvaluation() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID seriesId = UUID.randomUUID();
        when(personRepository.findUserIdByCookie("valid")).thenReturn(userId);
        when(badgeRepository.getSeriesRatingSummary(seriesId, userId))
                .thenReturn(new LinkedHashMap<>(Map.of("count", 1, "average", 5.0, "userRating", 5)));
        when(badgeService.getPendingNotifications(userId)).thenReturn(Collections.emptyList());

        mockMvc.perform(post("/api/badges/series-rating")
                        .cookie(new jakarta.servlet.http.Cookie("wdiAuth", "valid"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"seriesId\":\"" + seriesId + "\",\"rating\":5}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.userRating").value(5));

        verify(badgeRepository).upsertSeriesRating(userId, seriesId, 5);
        verify(badgeService).evaluateUserBadges(userId);
    }

    @Test
    void grantsFoundersFavoriteWhenFounderFollowsUser() throws Exception {
        UUID founderId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();

        Person founder = new Person();
        founder.setId(founderId);
        founder.setRole("KURUCU");

        Person target = new Person();
        target.setId(targetId);
        target.setNickname("yildiz");

        when(personRepository.findUserIdByCookie("founder-cookie")).thenReturn(founderId);
        when(personRepository.findById(founderId)).thenReturn(Optional.of(founder));
        when(personRepository.findByNickname("yildiz")).thenReturn(Optional.of(target));
        when(badgeRepository.toggleFollowUser(founderId, targetId, true)).thenReturn(true);

        mockMvc.perform(post("/api/badges/follow/yildiz")
                        .cookie(new jakarta.servlet.http.Cookie("wdiAuth", "founder-cookie")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.following").value(true))
                .andExpect(jsonPath("$.foundersFavoriteGranted").value(true));

        verify(badgeService).evaluateUserBadges(targetId);
    }

    @Test
    void enrichesCommentTreeWithShowcaseBadges() throws Exception {
        CommentRepository commentRepository = mock(CommentRepository.class);
        NotificationService notificationService = mock(NotificationService.class);
        SimpMessagingTemplate messagingTemplate = mock(SimpMessagingTemplate.class);
        WebPushService webPushService = mock(WebPushService.class);
        CommentController commentController = new CommentController(
                commentRepository, notificationService, messagingTemplate, webPushService,
                badgeService, badgeRepository, personRepository);
        MockMvc commentMvc = MockMvcBuilders.standaloneSetup(commentController).build();

        UUID contentId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        UUID replyAuthorId = UUID.randomUUID();

        CommentViewModel reply = new CommentViewModel();
        reply.setId(UUID.randomUUID());
        reply.setAuthorId(replyAuthorId);
        reply.setNickname("yanitci");
        reply.setComment("Güzel bölüm");

        CommentViewModel parent = new CommentViewModel();
        parent.setId(UUID.randomUUID());
        parent.setAuthorId(authorId);
        parent.setNickname("yorumcu");
        parent.setComment("Harika dizi");
        parent.setReplies(List.of(reply));

        when(commentRepository.getComments(contentId, null)).thenReturn(List.of(parent));
        when(badgeRepository.getShowcaseBadgesForUsers(Set.of(authorId, replyAuthorId), 2))
                .thenReturn(Map.of(
                        authorId, List.of(Map.of("code", "comment_master", "name", "Yorum Ustası", "icon", "fa-comments", "colorHex", "#00e5ff")),
                        replyAuthorId, List.of(Map.of("code", "first_step", "name", "İlk Adım", "icon", "fa-shoe-prints", "colorHex", "#ff4081"))
                ));

        commentMvc.perform(get("/api/video/comments").param("id", contentId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].badges[0].code").value("comment_master"))
                .andExpect(jsonPath("$[0].replies[0].badges[0].code").value("first_step"));
    }

    @Test
    void updatesAndClearsWatchStatusViaEndpoints() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID episodeId = UUID.randomUUID();
        UUID seriesId = UUID.randomUUID();

        when(personRepository.findUserIdByCookie("valid-cookie")).thenReturn(userId);
        when(badgeRepository.getWatchStatusForContent(userId, episodeId))
                .thenReturn(Map.of("resolvedContentId", episodeId.toString(), "resolvedContentType", "episode", "status", "WATCHING"));
        when(badgeRepository.upsertWatchStatus(userId, episodeId, "COMPLETED"))
                .thenReturn(Map.of("resolvedContentId", episodeId.toString(), "resolvedContentType", "episode", "status", "COMPLETED"));

        Map<String, Object> clearedMap = new LinkedHashMap<>();
        clearedMap.put("resolvedContentId", episodeId.toString());
        clearedMap.put("resolvedContentType", "episode");
        clearedMap.put("status", null);
        when(badgeRepository.deleteWatchStatus(userId, episodeId)).thenReturn(clearedMap);
        when(badgeService.evaluateUserBadges(userId)).thenReturn(Collections.emptyList());

        mockMvc.perform(get("/api/watch-status")
                        .param("contentId", episodeId.toString())
                        .cookie(new jakarta.servlet.http.Cookie("wdiAuth", "valid-cookie")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true))
                .andExpect(jsonPath("$.status").value("WATCHING"))
                .andExpect(jsonPath("$.resolvedContentId").value(episodeId.toString()))
                .andExpect(jsonPath("$.resolvedContentType").value("episode"));

        when(badgeRepository.getEpisodeWatchStatusesBySeries(userId, seriesId))
                .thenReturn(Map.of(episodeId.toString(), "COMPLETED"));

        mockMvc.perform(get("/api/watch-status/series/" + seriesId)
                        .cookie(new jakarta.servlet.http.Cookie("wdiAuth", "valid-cookie")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true))
                .andExpect(jsonPath("$.statuses['" + episodeId + "']").value("COMPLETED"));

        mockMvc.perform(post("/api/watch-status")
                        .cookie(new jakarta.servlet.http.Cookie("wdiAuth", "valid-cookie"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contentId\":\"" + episodeId + "\",\"status\":\"COMPLETED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        mockMvc.perform(post("/api/watch-status")
                        .cookie(new jakarta.servlet.http.Cookie("wdiAuth", "valid-cookie"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contentId\":\"" + episodeId + "\",\"status\":\"NONE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.status").value(""));

        verify(badgeService, times(2)).evaluateUserBadges(userId);
    }
}
