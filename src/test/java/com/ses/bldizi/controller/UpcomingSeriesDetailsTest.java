package com.ses.bldizi.controller;

import com.ses.bldizi.repository.ActorRepository;
import com.ses.bldizi.repository.MovieRepository;
import com.ses.bldizi.repository.SeriesRepository;
import com.ses.bldizi.service.SystemSettingService;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UpcomingSeriesDetailsTest {

    @Test
    void videoDetailsPopulatesSeriesFieldsForUpcomingSeries() {
        SeriesRepository seriesRepo = mock(SeriesRepository.class);
        MovieRepository movieRepo = mock(MovieRepository.class);
        ActorRepository actorRepo = mock(ActorRepository.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SystemSettingService settings = mock(SystemSettingService.class);

        UUID upcomingId = UUID.randomUUID();
        UUID seriesId = UUID.randomUUID();
        Map<String, Object> upcomingRow = new HashMap<>();
        upcomingRow.put("ID", upcomingId);
        upcomingRow.put("name", "Park Hanhoo's Manager");
        upcomingRow.put("type", "Series");
        upcomingRow.put("ReferenceId", seriesId);
        upcomingRow.put("Slug", "park-hanhoos-manager");
        upcomingRow.put("Genre", "BL");

        Map<String, Object> linkedSeries = new HashMap<>();
        linkedSeries.put("ID", seriesId.toString());
        linkedSeries.put("name", "Park Hanhoo's Manager");
        linkedSeries.put("slug", "park-hanhoos-manager-series");
        linkedSeries.put("SeriesType", "BL");
        linkedSeries.put("Category", "BL,Romance");

        when(seriesRepo.findEpisodeDetails(upcomingId)).thenReturn(null);
        when(movieRepo.findMovieDetails(upcomingId)).thenReturn(null);
        when(jdbc.queryForList(contains("FROM Upcoming WHERE ID = ?"), eq(upcomingId)))
                .thenReturn(List.of(upcomingRow));
        when(seriesRepo.findSeriesDetails(seriesId)).thenReturn(linkedSeries);
        when(seriesRepo.countEpisodesBySeriesId(seriesId)).thenReturn(0);
        when(actorRepo.getCastForSeries(seriesId)).thenReturn(Collections.emptyList());

        VideoController controller = new VideoController(seriesRepo, movieRepo, actorRepo, jdbc, settings);
        ResponseEntity<Map<String, Object>> resp = controller.getVideoDetails(upcomingId);

        assertEquals(200, resp.getStatusCode().value());
        assertNotNull(resp.getBody());
        assertEquals(true, resp.getBody().get("isUpcoming"));
        assertEquals(seriesId.toString(), resp.getBody().get("seriesId"));
        assertEquals("park-hanhoos-manager-series", resp.getBody().get("seriesSlug"));
    }

    @Test
    void seriesDetailsFallsBackToUpcomingWhenNoSeriesRowExists() {
        SeriesRepository seriesRepo = mock(SeriesRepository.class);
        ActorRepository actorRepo = mock(ActorRepository.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);

        UUID upcomingId = UUID.randomUUID();
        Map<String, Object> upcomingRow = new HashMap<>();
        upcomingRow.put("ID", upcomingId);
        upcomingRow.put("name", "Park Hanhoo's Manager");
        upcomingRow.put("Slug", "park-hanhoos-manager");
        upcomingRow.put("Genre", "BL");
        upcomingRow.put("Country", "South Korea");
        upcomingRow.put("Language", "Korean");

        when(seriesRepo.findSeriesBySlug("park-hanhoos-manager")).thenReturn(null);
        when(jdbc.queryForList(contains("FROM Upcoming"), eq("park-hanhoos-manager"), eq("park-hanhoos-manager"), eq("park-hanhoos-manager"), eq("park-hanhoos-manager")))
                .thenReturn(List.of(upcomingRow));

        SeriesController controller = new SeriesController(seriesRepo, actorRepo, jdbc);
        ResponseEntity<Map<String, Object>> resp = controller.getSeriesDetails("park-hanhoos-manager", null, null);

        assertEquals(200, resp.getStatusCode().value());
        assertNotNull(resp.getBody());
        assertEquals("Park Hanhoo's Manager", resp.getBody().get("title"));
        assertEquals(true, resp.getBody().get("isUpcoming"));
        assertEquals(0, resp.getBody().get("totalEpisodes"));
        assertEquals(List.of(), resp.getBody().get("episodes"));
    }
}
