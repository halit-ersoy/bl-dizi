package com.ses.bldizi.controller;

import com.ses.bldizi.service.BadgeService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.*;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class SavedControllerTest {

    private JdbcTemplate jdbcTemplate;
    private BadgeService badgeService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        badgeService = mock(BadgeService.class);
        SavedController controller = new SavedController(jdbcTemplate, badgeService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void addsUpcomingContentToListWhenNotYetPublished() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID listId = UUID.randomUUID();
        UUID upcomingId = UUID.randomUUID();

        when(jdbcTemplate.queryForObject(contains("FROM Person WHERE ID = ?"), eq(Integer.class), eq(userId.toString())))
                .thenReturn(1);
        when(jdbcTemplate.queryForList(contains("FROM BLDizi_UserLists WHERE UserID = ? AND Name = ?"),
                eq(userId.toString()), eq("asd")))
                .thenReturn(List.of(Map.of("ID", listId.toString())));
        when(jdbcTemplate.queryForObject(contains("FROM Movie WHERE ID = ?"), eq(Integer.class), eq(upcomingId.toString())))
                .thenReturn(0);
        when(jdbcTemplate.queryForObject(contains("FROM Series WHERE ID = ?"), eq(Integer.class), eq(upcomingId.toString())))
                .thenReturn(0);
        when(jdbcTemplate.queryForObject(contains("FROM Episode WHERE ID = ?"), eq(String.class), eq(upcomingId.toString())))
                .thenReturn(null);

        Map<String, Object> upcomingRow = new HashMap<>();
        upcomingRow.put("ID", upcomingId.toString());
        upcomingRow.put("ReferenceId", null);
        when(jdbcTemplate.queryForList(contains("FROM Upcoming WHERE ID = ?"), eq(upcomingId.toString())))
                .thenReturn(List.of(upcomingRow));

        when(jdbcTemplate.queryForObject(contains("FROM BLDizi_UserListItems WHERE ListID = ? AND VideoID = ?"),
                eq(Integer.class), eq(listId), eq(upcomingId.toString())))
                .thenReturn(0);
        when(badgeService.getPendingNotifications(userId)).thenReturn(Collections.emptyList());

        mockMvc.perform(post("/api/saved/add")
                        .cookie(new Cookie("wdiAuth", userId.toString()))
                        .param("title", "asd")
                        .param("videoId", upcomingId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.Result").value(1))
                .andExpect(jsonPath("$.Message").value("Added to list"));

        verify(jdbcTemplate).update(
                contains("INSERT INTO BLDizi_UserListItems"),
                eq(listId), eq(upcomingId.toString()), eq("upcoming"));
    }

    @Test
    void resolvesPublishedUpcomingReferenceToSeriesWhenAddingToList() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID listId = UUID.randomUUID();
        UUID upcomingId = UUID.randomUUID();
        UUID episodeId = UUID.randomUUID();
        UUID seriesId = UUID.randomUUID();

        when(jdbcTemplate.queryForObject(contains("FROM Person WHERE ID = ?"), eq(Integer.class), eq(userId.toString())))
                .thenReturn(1);
        when(jdbcTemplate.queryForList(contains("FROM BLDizi_UserLists WHERE UserID = ? AND Name = ?"),
                eq(userId.toString()), eq("asd")))
                .thenReturn(List.of(Map.of("ID", listId.toString())));
        when(jdbcTemplate.queryForObject(contains("FROM Movie WHERE ID = ?"), eq(Integer.class), anyString()))
                .thenReturn(0);
        when(jdbcTemplate.queryForObject(contains("FROM Series WHERE ID = ?"), eq(Integer.class), anyString()))
                .thenReturn(0);
        when(jdbcTemplate.queryForObject(contains("FROM Episode WHERE ID = ?"), eq(String.class), eq(upcomingId.toString())))
                .thenReturn(null);
        when(jdbcTemplate.queryForObject(contains("FROM Episode WHERE ID = ?"), eq(String.class), eq(episodeId.toString())))
                .thenReturn(seriesId.toString());

        Map<String, Object> upcomingRow = new HashMap<>();
        upcomingRow.put("ID", upcomingId.toString());
        upcomingRow.put("ReferenceId", episodeId.toString());
        when(jdbcTemplate.queryForList(contains("FROM Upcoming WHERE ID = ?"), eq(upcomingId.toString())))
                .thenReturn(List.of(upcomingRow));

        when(jdbcTemplate.queryForObject(contains("FROM BLDizi_UserListItems WHERE ListID = ? AND VideoID = ?"),
                eq(Integer.class), eq(listId), eq(seriesId.toString())))
                .thenReturn(0);

        mockMvc.perform(post("/api/saved/add")
                        .cookie(new Cookie("wdiAuth", userId.toString()))
                        .param("title", "asd")
                        .param("videoId", upcomingId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.Result").value(1));

        verify(jdbcTemplate).update(
                contains("INSERT INTO BLDizi_UserListItems"),
                eq(listId), eq(seriesId.toString()), eq("series"));
    }

    @Test
    void rejectsUnknownVideoIdWithVideoNotFound() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID listId = UUID.randomUUID();
        UUID unknownId = UUID.randomUUID();

        when(jdbcTemplate.queryForObject(contains("FROM Person WHERE ID = ?"), eq(Integer.class), eq(userId.toString())))
                .thenReturn(1);
        when(jdbcTemplate.queryForList(contains("FROM BLDizi_UserLists WHERE UserID = ? AND Name = ?"),
                eq(userId.toString()), eq("asd")))
                .thenReturn(List.of(Map.of("ID", listId.toString())));
        when(jdbcTemplate.queryForObject(contains("FROM Movie WHERE ID = ?"), eq(Integer.class), eq(unknownId.toString())))
                .thenReturn(0);
        when(jdbcTemplate.queryForObject(contains("FROM Series WHERE ID = ?"), eq(Integer.class), eq(unknownId.toString())))
                .thenReturn(0);
        when(jdbcTemplate.queryForObject(contains("FROM Episode WHERE ID = ?"), eq(String.class), eq(unknownId.toString())))
                .thenReturn(null);
        when(jdbcTemplate.queryForList(contains("FROM Upcoming WHERE ID = ?"), eq(unknownId.toString())))
                .thenReturn(Collections.emptyList());

        mockMvc.perform(post("/api/saved/add")
                        .cookie(new Cookie("wdiAuth", userId.toString()))
                        .param("title", "asd")
                        .param("videoId", unknownId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.Result").value(0))
                .andExpect(jsonPath("$.Message").value("Video not found"));
    }

    @Test
    void removesBothUpcomingAndResolvedTargetFromAllLists() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID upcomingId = UUID.randomUUID();
        UUID seriesId = UUID.randomUUID();

        when(jdbcTemplate.queryForObject(contains("FROM Person WHERE ID = ?"), eq(Integer.class), eq(userId.toString())))
                .thenReturn(1);
        when(jdbcTemplate.queryForObject(contains("FROM Movie WHERE ID = ?"), eq(Integer.class), anyString()))
                .thenReturn(0);
        when(jdbcTemplate.queryForObject(contains("FROM Series WHERE ID = ?"), eq(Integer.class), eq(upcomingId.toString())))
                .thenReturn(0);
        when(jdbcTemplate.queryForObject(contains("FROM Series WHERE ID = ?"), eq(Integer.class), eq(seriesId.toString())))
                .thenReturn(1);
        when(jdbcTemplate.queryForObject(contains("FROM Episode WHERE ID = ?"), eq(String.class), eq(upcomingId.toString())))
                .thenReturn(null);

        Map<String, Object> upcomingRow = new HashMap<>();
        upcomingRow.put("ID", upcomingId.toString());
        upcomingRow.put("ReferenceId", seriesId.toString());
        when(jdbcTemplate.queryForList(contains("FROM Upcoming WHERE ID = ?"), eq(upcomingId.toString())))
                .thenReturn(List.of(upcomingRow));

        mockMvc.perform(post("/api/saved/remove")
                        .cookie(new Cookie("wdiAuth", userId.toString()))
                        .param("videoId", upcomingId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.Result").value(1));

        verify(jdbcTemplate).update(
                contains("DELETE FROM BLDizi_UserListItems"),
                eq(upcomingId.toString()), eq(seriesId.toString()), eq(userId.toString()));
    }
}
