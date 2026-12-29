package com.ses.bldizi.controller;

import com.ses.bldizi.model.CastMemberDto;
import com.ses.bldizi.repository.ActorRepository;
import com.ses.bldizi.repository.MovieRepository;
import com.ses.bldizi.repository.SeriesRepository;
import com.ses.bldizi.service.SystemSettingService;
import com.ses.bldizi.service.UpcomingMetadataService;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UpcomingSeriesDetailsTest {

    @Test
    void videoDetailsPopulatesSeriesFieldsAndEnrichesMetadataForUpcomingSeries() {
        SeriesRepository seriesRepo = mock(SeriesRepository.class);
        MovieRepository movieRepo = mock(MovieRepository.class);
        ActorRepository actorRepo = mock(ActorRepository.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SystemSettingService settings = mock(SystemSettingService.class);
        UpcomingMetadataService metadataService = mock(UpcomingMetadataService.class);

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

        CastMemberDto actor = new CastMemberDto();
        actor.setName("Actor One");
        when(metadataService.parseCastData(any())).thenReturn(Collections.emptyList());
        when(metadataService.enrichAndPersist(eq(upcomingId.toString()), eq("Park Hanhoo's Manager"), eq(false), isNull(), any(), any(), any(), anyList()))
                .thenReturn(new UpcomingMetadataService.UpcomingMetadata("TMDB summary", "2026", "KR", "ko", List.of(actor)));

        when(seriesRepo.findEpisodeDetails(upcomingId)).thenReturn(null);
        when(movieRepo.findMovieDetails(upcomingId)).thenReturn(null);
        when(jdbc.queryForList(contains("FROM Upcoming WHERE ID = ?"), eq(upcomingId)))
                .thenReturn(List.of(upcomingRow));
        when(seriesRepo.findSeriesDetails(seriesId)).thenReturn(linkedSeries);
        when(seriesRepo.countEpisodesBySeriesId(seriesId)).thenReturn(0);
        when(actorRepo.getCastForSeries(seriesId)).thenReturn(Collections.emptyList());

        VideoController controller = new VideoController(seriesRepo, movieRepo, actorRepo, jdbc, settings, metadataService);
        ResponseEntity<Map<String, Object>> resp = controller.getVideoDetails(upcomingId);

        assertEquals(200, resp.getStatusCode().value());
        assertNotNull(resp.getBody());
        assertEquals(true, resp.getBody().get("isUpcoming"));
        assertEquals(seriesId.toString(), resp.getBody().get("seriesId"));
        assertEquals("park-hanhoos-manager-series", resp.getBody().get("seriesSlug"));
        assertEquals("TMDB summary", resp.getBody().get("plot"));
        assertEquals("KR", resp.getBody().get("country"));
        assertEquals(1, ((List<?>) resp.getBody().get("cast")).size());
    }

    @Test
    void seriesDetailsFallsBackToUpcomingAndEnrichesMetadataWhenNoSeriesRowExists() {
        SeriesRepository seriesRepo = mock(SeriesRepository.class);
        ActorRepository actorRepo = mock(ActorRepository.class);
        UpcomingMetadataService metadataService = mock(UpcomingMetadataService.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);

        UUID upcomingId = UUID.randomUUID();
        Map<String, Object> upcomingRow = new HashMap<>();
        upcomingRow.put("ID", upcomingId);
        upcomingRow.put("name", "Park Hanhoo's Manager");
        upcomingRow.put("Slug", "park-hanhoos-manager");
        upcomingRow.put("Genre", "BL");
        upcomingRow.put("Country", "South Korea");
        upcomingRow.put("Language", "Korean");

        CastMemberDto actor = new CastMemberDto();
        actor.setName("Lead Actor");
        when(metadataService.parseCastData(any())).thenReturn(Collections.emptyList());
        when(metadataService.enrichAndPersist(eq(upcomingId.toString()), eq("Park Hanhoo's Manager"), eq(false), isNull(), any(), eq("South Korea"), eq("Korean"), anyList()))
                .thenReturn(new UpcomingMetadataService.UpcomingMetadata("Auto fetched plot", "2026", "South Korea", "Korean", List.of(actor)));

        when(seriesRepo.findSeriesBySlug("park-hanhoos-manager")).thenReturn(null);
        when(jdbc.queryForList(contains("FROM Upcoming"), eq("park-hanhoos-manager"), eq("park-hanhoos-manager"), eq("park-hanhoos-manager"), eq("park-hanhoos-manager")))
                .thenReturn(List.of(upcomingRow));

        SeriesController controller = new SeriesController(seriesRepo, actorRepo, metadataService, jdbc);
        ResponseEntity<Map<String, Object>> resp = controller.getSeriesDetails("park-hanhoos-manager", null, null);

        assertEquals(200, resp.getStatusCode().value());
        assertNotNull(resp.getBody());
        assertEquals("Park Hanhoo's Manager", resp.getBody().get("title"));
        assertEquals(true, resp.getBody().get("isUpcoming"));
        assertEquals("Auto fetched plot", resp.getBody().get("summary"));
        assertEquals(1, ((List<?>) resp.getBody().get("cast")).size());
        assertEquals(0, resp.getBody().get("totalEpisodes"));
        assertEquals(List.of(), resp.getBody().get("episodes"));
    }
}
