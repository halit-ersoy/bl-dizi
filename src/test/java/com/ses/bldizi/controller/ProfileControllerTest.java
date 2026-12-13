package com.ses.bldizi.controller;

import com.ses.bldizi.model.Person;
import com.ses.bldizi.repository.BadgeRepository;
import com.ses.bldizi.repository.PersonRepository;
import com.ses.bldizi.service.BadgeService;
import com.ses.bldizi.service.ProfileService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ProfileControllerTest {

    private ProfileService profileService;
    private PersonRepository personRepository;
    private BadgeService badgeService;
    private BadgeRepository badgeRepository;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        profileService = mock(ProfileService.class);
        personRepository = mock(PersonRepository.class);
        badgeService = mock(BadgeService.class);
        badgeRepository = mock(BadgeRepository.class);
        ProfileController controller = new ProfileController(profileService, personRepository, badgeService, badgeRepository);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void servesProfileHtmlForOwnAndNicknameRoutes() throws Exception {
        mockMvc.perform(get("/profile"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML));

        mockMvc.perform(get("/profile/user.name_1"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML));
    }

    @Test
    void validatesBioLengthAndUpdatesWhenAuthenticated() throws Exception {
        UUID userId = UUID.randomUUID();
        when(personRepository.findUserIdByCookie("valid-cookie")).thenReturn(userId);

        mockMvc.perform(post("/api/profile/bio")
                        .cookie(new jakarta.servlet.http.Cookie("wdiAuth", "valid-cookie"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bio\":\"Merhaba BL Dizi!\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.bio").value("Merhaba BL Dizi!"));

        verify(personRepository).updateBio(userId, "Merhaba BL Dizi!");

        String tooLong = "a".repeat(301);
        mockMvc.perform(post("/api/profile/bio")
                        .cookie(new jakarta.servlet.http.Cookie("wdiAuth", "valid-cookie"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bio\":\"" + tooLong + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void updatesPrivacySettingsWhenAuthenticated() throws Exception {
        UUID userId = UUID.randomUUID();
        when(personRepository.findUserIdByCookie("valid-cookie")).thenReturn(userId);

        mockMvc.perform(post("/api/profile/privacy")
                        .cookie(new jakarta.servlet.http.Cookie("wdiAuth", "valid-cookie"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isProfilePublic\":false,\"showWatchHistory\":false,\"showLists\":true,\"showComments\":false,\"showRequests\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.privacy.isProfilePublic").value(false))
                .andExpect(jsonPath("$.privacy.showWatchHistory").value(false))
                .andExpect(jsonPath("$.privacy.showLists").value(true));

        verify(personRepository).updatePrivacySettings(userId, false, false, true, false, true);
    }

    @Test
    void returnsProfilePayloadForUserNickname() throws Exception {
        when(profileService.buildProfileData("mina", null))
                .thenReturn(Map.of("status", 200, "success", true, "profile", Map.of("nickname", "mina")));

        mockMvc.perform(get("/api/profile/user/mina"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.profile.nickname").value("mina"));
    }

    @Test
    void updatesAndValidatesProfileCosmetics() throws Exception {
        UUID userId = UUID.randomUUID();
        when(personRepository.findUserIdByCookie("valid-cookie")).thenReturn(userId);
        when(badgeService.updateUserCosmetics(userId, "neon_rookie", "title_newcomer"))
                .thenReturn(Map.of("activeFrame", "neon_rookie"));

        mockMvc.perform(post("/api/profile/cosmetics")
                        .cookie(new jakarta.servlet.http.Cookie("wdiAuth", "valid-cookie"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"avatarFrame\":\"neon_rookie\",\"profileTitle\":\"title_newcomer\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.cosmetics.activeFrame").value("neon_rookie"));

        when(badgeService.updateUserCosmetics(userId, "mythic_prism", null))
                .thenThrow(new IllegalStateException("Bu çerçeve kilitli."));

        mockMvc.perform(post("/api/profile/cosmetics")
                        .cookie(new jakarta.servlet.http.Cookie("wdiAuth", "valid-cookie"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"avatarFrame\":\"mythic_prism\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void returnsFollowersAndFollowingFeedAndBlocksPrivateProfiles() throws Exception {
        UUID targetId = UUID.randomUUID();
        UUID viewerId = UUID.randomUUID();
        Person target = new Person();
        target.setId(targetId);
        target.setNickname("kai");
        target.setProfilePublic(true);

        when(personRepository.findByNickname("kai")).thenReturn(Optional.of(target));
        when(personRepository.findUserIdByCookie("viewer")).thenReturn(viewerId);
        when(badgeRepository.getFollowUsers(targetId, true, viewerId))
                .thenReturn(List.of(Map.of("nickname", "suho", "isFollowing", true)));

        mockMvc.perform(get("/api/profile/user/kai/followers")
                        .cookie(new jakarta.servlet.http.Cookie("wdiAuth", "viewer")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.users[0].nickname").value("suho"));

        target.setProfilePublic(false);
        mockMvc.perform(get("/api/profile/user/kai/followers")
                        .cookie(new jakarta.servlet.http.Cookie("wdiAuth", "viewer")))
                .andExpect(status().isForbidden());

        when(profileService.fetchFollowingFeed(viewerId))
                .thenReturn(List.of(Map.of("activityType", "comment", "nickname", "suho")));
        mockMvc.perform(get("/api/profile/following-feed")
                        .cookie(new jakarta.servlet.http.Cookie("wdiAuth", "viewer")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.items[0].nickname").value("suho"));
    }
}
