package com.ses.bldizi.service;

import com.ses.bldizi.model.CastMemberDto;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SuppressWarnings({"SqlResolve", "SqlNoDataSourceInspection"})
class UpcomingMetadataServiceTest {

    @Test
    void prefersNativeTurkishOverviewFromTmdbDetailsWithoutTranslating() {
        TmdbService tmdb = mock(TmdbService.class);
        TvMazeService tvMaze = mock(TvMazeService.class);
        TranslationService translation = mock(TranslationService.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);

        UUID upcomingId = UUID.randomUUID();
        Map<String, Object> tmdbItem = new HashMap<>();
        tmdbItem.put("id", 12345);
        tmdbItem.put("overview", "A gripping BL drama.");
        tmdbItem.put("first_air_date", "2026-12-30");
        tmdbItem.put("origin_country", List.of("KR"));
        tmdbItem.put("original_language", "ko");

        Map<String, Object> trDetails = Map.of("overview", "Sürükleyici bir Güney Kore BL dizisi.");

        CastMemberDto actor = new CastMemberDto();
        actor.setName("Kim Min");

        when(tmdb.search("Park Hanhoo's Manager", "tv")).thenReturn(List.of(tmdbItem));
        when(tmdb.getDetails(12345, "tv")).thenReturn(trDetails);
        when(tmdb.getCast(12345, "tv")).thenReturn(List.of(actor));
        when(translation.isAlreadyTurkish("Sürükleyici bir Güney Kore BL dizisi.")).thenReturn(true);

        UpcomingMetadataService service = new UpcomingMetadataService(tmdb, tvMaze, translation, jdbc);
        UpcomingMetadataService.UpcomingMetadata result = service.enrichAndPersist(
                upcomingId.toString(), "Park Hanhoo's Manager", false, null, null, null, null, Collections.emptyList());

        assertEquals("Sürükleyici bir Güney Kore BL dizisi.", result.summary());
        assertEquals("2026", result.year());
        assertEquals("KR", result.country());
        assertEquals("ko", result.language());
        assertEquals(1, result.cast().size());

        verify(translation, never()).translateToTurkish(anyString());
        verify(jdbc, timeout(2000)).update(contains("UPDATE Upcoming SET Summary = CASE"), eq("%Bu yapım çok yakında%"), eq("Sürükleyici bir Güney Kore BL dizisi."), eq(upcomingId));
        verify(jdbc, timeout(2000)).update(contains("UPDATE Upcoming SET CastData"), contains("Kim Min"), eq(upcomingId));
        verifyNoInteractions(tvMaze);
    }

    @Test
    void translatesEnglishTmdbOverviewToTurkishBeforePersisting() {
        TmdbService tmdb = mock(TmdbService.class);
        TvMazeService tvMaze = mock(TvMazeService.class);
        TranslationService translation = mock(TranslationService.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);

        UUID upcomingId = UUID.randomUUID();
        Map<String, Object> tmdbItem = new HashMap<>();
        tmdbItem.put("id", 555);
        tmdbItem.put("overview", "Two office workers fall in love.");

        when(tmdb.search("Office Romance", "tv")).thenReturn(List.of(tmdbItem));
        when(tmdb.getDetails(555, "tv")).thenReturn(Collections.emptyMap());
        when(translation.isAlreadyTurkish("Two office workers fall in love.")).thenReturn(false);
        when(translation.translateToTurkish("Two office workers fall in love.")).thenReturn("İki ofis çalışanı aşık olur.");

        UpcomingMetadataService service = new UpcomingMetadataService(tmdb, tvMaze, translation, jdbc);
        UpcomingMetadataService.UpcomingMetadata result = service.enrichAndPersist(
                upcomingId.toString(), "Office Romance", false, null, null, null, null, Collections.emptyList());

        assertEquals("İki ofis çalışanı aşık olur.", result.summary());
        verify(jdbc, timeout(2000)).update(contains("UPDATE Upcoming SET Summary = CASE"), eq("%Bu yapım çok yakında%"), eq("İki ofis çalışanı aşık olur."), eq(upcomingId));
    }

    @Test
    void fallsBackToTvMazeStripsHtmlAndTranslatesToTurkish() {
        TmdbService tmdb = mock(TmdbService.class);
        TvMazeService tvMaze = mock(TvMazeService.class);
        TranslationService translation = mock(TranslationService.class);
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
        when(translation.isAlreadyTurkish("Hello world!")).thenReturn(false);
        when(translation.translateToTurkish("Hello world!")).thenReturn("Merhaba dünya!");

        UpcomingMetadataService service = new UpcomingMetadataService(tmdb, tvMaze, translation, jdbc);
        UpcomingMetadataService.UpcomingMetadata result = service.enrichAndPersist(
                upcomingId.toString(), "Some Show", false, "Bu yapım çok yakında yayınlanacaktır.", null, null, null, Collections.emptyList());

        assertEquals("Merhaba dünya!", result.summary());
        assertEquals(1, result.cast().size());
        verify(jdbc, timeout(2000)).update(contains("UPDATE Upcoming SET Summary = CASE"), eq("%Bu yapım çok yakında%"), eq("Merhaba dünya!"), eq(upcomingId));
    }

    @Test
    void translatesExistingEnglishUpcomingSummaryAndUpdatesDbOptimistically() {
        TmdbService tmdb = mock(TmdbService.class);
        TvMazeService tvMaze = mock(TvMazeService.class);
        TranslationService translation = mock(TranslationService.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);

        UUID upcomingId = UUID.randomUUID();
        CastMemberDto actor = new CastMemberDto();
        actor.setName("Existing Actor");

        when(translation.isAlreadyTurkish("A story about friendship and love.")).thenReturn(false);
        when(translation.translateToTurkish("A story about friendship and love.")).thenReturn("Arkadaşlık ve aşk üzerine bir hikaye.");

        UpcomingMetadataService service = new UpcomingMetadataService(tmdb, tvMaze, translation, jdbc);
        UpcomingMetadataService.UpcomingMetadata result = service.enrichAndPersist(
                upcomingId.toString(), "Ready Show", false, "A story about friendship and love.", "2026", "JP", "ja", List.of(actor));

        assertEquals("Arkadaşlık ve aşk üzerine bir hikaye.", result.summary());
        verifyNoInteractions(tmdb, tvMaze);
        verify(jdbc, timeout(2000)).update(
                "UPDATE Upcoming SET Summary = ? WHERE ID = ? AND Summary = ?",
                "Arkadaşlık ve aşk üzerine bir hikaye.", upcomingId, "A story about friendship and love.");
    }

    @Test
    void doesNotPersistUntranslatedEnglishWhenTranslationReturnsUnchanged() {
        TmdbService tmdb = mock(TmdbService.class);
        TvMazeService tvMaze = mock(TvMazeService.class);
        TranslationService translation = mock(TranslationService.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);

        UUID upcomingId = UUID.randomUUID();
        Map<String, Object> tmdbItem = Map.of("id", 99, "overview", "English plot text.");
        when(tmdb.search("Show X", "tv")).thenReturn(List.of(tmdbItem));
        when(tmdb.getDetails(99, "tv")).thenReturn(Collections.emptyMap());
        when(translation.isAlreadyTurkish("English plot text.")).thenReturn(false);
        when(translation.translateToTurkish("English plot text.")).thenReturn("English plot text.");

        UpcomingMetadataService service = new UpcomingMetadataService(tmdb, tvMaze, translation, jdbc);
        service.enrichAndPersist(upcomingId.toString(), "Show X", false, null, null, null, null, Collections.emptyList());

        verify(jdbc, after(200).never()).update(contains("UPDATE Upcoming SET Summary"), any(), any(), any());
    }

    @Test
    void skipsExternalAndTranslationCallsWhenTurkishSummaryAndCastAlreadyExist() {
        TmdbService tmdb = mock(TmdbService.class);
        TvMazeService tvMaze = mock(TvMazeService.class);
        TranslationService translation = mock(TranslationService.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);

        CastMemberDto actor = new CastMemberDto();
        actor.setName("Existing Actor");

        when(translation.isAlreadyTurkish("Gerçek bir Türkçe dizi özeti.")).thenReturn(true);

        UpcomingMetadataService service = new UpcomingMetadataService(tmdb, tvMaze, translation, jdbc);
        UpcomingMetadataService.UpcomingMetadata result = service.enrichAndPersist(
                UUID.randomUUID().toString(), "Ready Show", false, "Gerçek bir Türkçe dizi özeti.", "2025", "TH", "th", List.of(actor));

        assertEquals("Gerçek bir Türkçe dizi özeti.", result.summary());
        assertEquals(1, result.cast().size());
        verifyNoInteractions(tmdb, tvMaze, jdbc);
        verify(translation, never()).translateToTurkish(anyString());
    }

    @Test
    void translatesEnglishSeriesSummaryAndPersistsToSeriesTable() {
        TmdbService tmdb = mock(TmdbService.class);
        TvMazeService tvMaze = mock(TvMazeService.class);
        TranslationService translation = mock(TranslationService.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);

        UUID seriesId = UUID.randomUUID();
        when(translation.isAlreadyTurkish("The story of a young manager.")).thenReturn(false);
        when(translation.translateToTurkish("The story of a young manager.")).thenReturn("Genç bir menajerin hikayesi.");

        UpcomingMetadataService service = new UpcomingMetadataService(tmdb, tvMaze, translation, jdbc);
        String result = service.ensureTurkishAndPersistForSeries(seriesId, "The story of a young manager.");

        assertEquals("Genç bir menajerin hikayesi.", result);
        verify(jdbc, timeout(2000)).update(
                "UPDATE Series SET Summary = ? WHERE ID = ? AND Summary = ?",
                "Genç bir menajerin hikayesi.", seriesId, "The story of a young manager.");
    }

    @Test
    void detectsTurkishVsEnglishPlotSummariesAccurately() {
        TranslationService service = new TranslationService();
        assertFalse(service.isAlreadyTurkish("The story follows a young man who meets his rival at work and falls in love."));
        assertFalse(service.isAlreadyTurkish("Two classmates discover hidden feelings after a rainy evening."));
        assertTrue(service.isAlreadyTurkish("İki sınıf arkadaşı yağmurlu bir akşamın ardından gizli duygularını keşfeder."));
        assertTrue(service.isAlreadyTurkish("Bu dizi iki genç ve bir ailenin hikayesi."));
    }
}
