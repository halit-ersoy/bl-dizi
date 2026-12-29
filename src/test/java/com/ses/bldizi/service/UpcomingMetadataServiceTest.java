package com.ses.bldizi.service;

import com.ses.bldizi.model.CastMemberDto;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UpcomingMetadataServiceTest {

    @Test
    void fetchesFromTmdbAndPersistsSummaryAndCastAsynchronously() {
        TmdbService tmdb = mock(TmdbService.class);
        TvMazeService tvMaze = mock(TvMazeService.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);

        UUID upcomingId = UUID.randomUUID();
        Map<String, Object> tmdbItem = new HashMap<>();
        tmdbItem.put("id", 12345);
        tmdbItem.put("overview", "A gripping BL drama.");
        tmdbItem.put("first_air_date", "2026-12-30");
        tmdbItem.put("origin_country", List.of("KR"));
        tmdbItem.put("original_language", "ko");

        CastMemberDto actor = new CastMemberDto();
        actor.setName("Kim Min");
        actor.setCharacterName("Hanhoo");

        when(tmdb.search("Park Hanhoo's Manager", "tv")).thenReturn(List.of(tmdbItem));
        when(tmdb.getCast(12345, "tv")).thenReturn(List.of(actor));

        UpcomingMetadataService service = new UpcomingMetadataService(tmdb, tvMaze, jdbc);
        UpcomingMetadataService.UpcomingMetadata result = service.enrichAndPersist(
                upcomingId.toString(), "Park Hanhoo's Manager", false, null, null, null, null, Collections.emptyList());

        assertEquals("A gripping BL drama.", result.summary());
        assertEquals("2026", result.year());
        assertEquals("KR", result.country());
        assertEquals("ko", result.language());
        assertEquals(1, result.cast().size());
        assertEquals("Kim Min", result.cast().getFirst().getName());

        verify(jdbc, timeout(2000)).update(contains("UPDATE Upcoming SET Summary"), eq("A gripping BL drama."), contains("Kim Min"), eq(upcomingId));
        verifyNoInteractions(tvMaze);
    }

    @Test
    void fallsBackToTvMazeAndStripsHtmlTagsWhenTmdbEmpty() {
        TmdbService tmdb = mock(TmdbService.class);
        TvMazeService tvMaze = mock(TvMazeService.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);

        UUID upcomingId = UUID.randomUUID();
        when(tmdb.search("Some Show", "tv")).thenReturn(Collections.emptyList());

        Map<String, Object> show = new HashMap<>();
        show.put("id", 77);
        show.put("summary", "<p><b>Hello</b> world!</p>");
        Map<String, Object> wrapper = Map.of("show", show);

        CastMemberDto actor = new CastMemberDto();
        actor.setName("Lee Ji");

        when(tvMaze.searchSeries("Some Show")).thenReturn(List.of(wrapper));
        when(tvMaze.getShowCast(77)).thenReturn(List.of(actor));

        UpcomingMetadataService service = new UpcomingMetadataService(tmdb, tvMaze, jdbc);
        UpcomingMetadataService.UpcomingMetadata result = service.enrichAndPersist(
                upcomingId.toString(), "Some Show", false, "Bu yapım çok yakında yayınlanacaktır.", null, null, null, Collections.emptyList());

        assertEquals("Hello world!", result.summary());
        assertEquals(1, result.cast().size());
        verify(jdbc, timeout(2000)).update(contains("UPDATE Upcoming SET Summary"), eq("Hello world!"), contains("Lee Ji"), eq(upcomingId));
    }

    @Test
    void skipsExternalCallsWhenSummaryAndCastAlreadyExist() {
        TmdbService tmdb = mock(TmdbService.class);
        TvMazeService tvMaze = mock(TvMazeService.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);

        CastMemberDto actor = new CastMemberDto();
        actor.setName("Existing Actor");

        UpcomingMetadataService service = new UpcomingMetadataService(tmdb, tvMaze, jdbc);
        UpcomingMetadataService.UpcomingMetadata result = service.enrichAndPersist(
                UUID.randomUUID().toString(), "Ready Show", false, "Real summary", "2025", "TH", "th", List.of(actor));

        assertEquals("Real summary", result.summary());
        assertEquals(1, result.cast().size());
        verifyNoInteractions(tmdb, tvMaze, jdbc);
    }
}
