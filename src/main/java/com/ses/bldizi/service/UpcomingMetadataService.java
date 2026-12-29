package com.ses.bldizi.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ses.bldizi.model.CastMemberDto;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

@Service
@SuppressWarnings({"SqlResolve", "SqlNoDataSourceInspection"})
public class UpcomingMetadataService {

    public static final String PLACEHOLDER_PREFIX = "Bu yapım çok yakında";

    private final TmdbService tmdbService;
    private final TvMazeService tvMazeService;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public record UpcomingMetadata(
            String summary,
            Object year,
            String country,
            String language,
            List<CastMemberDto> cast
    ) {}

    public UpcomingMetadataService(TmdbService tmdbService,
                                   TvMazeService tvMazeService,
                                   JdbcTemplate jdbcTemplate) {
        this.tmdbService = tmdbService;
        this.tvMazeService = tvMazeService;
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<CastMemberDto> parseCastData(Object castDataObj) {
        if (castDataObj == null) {
            return Collections.emptyList();
        }
        try {
            String cdStr = castDataObj.toString();
            if (!cdStr.isBlank()) {
                List<CastMemberDto> parsed = objectMapper.readValue(cdStr, new TypeReference<>() {});
                return parsed != null ? parsed : Collections.emptyList();
            }
        } catch (Exception ignored) {
        }
        return Collections.emptyList();
    }

    public UpcomingMetadata enrichAndPersist(String upcomingIdStr,
                                             String title,
                                             boolean isMovie,
                                             String currentSummary,
                                             Object currentYear,
                                             String currentCountry,
                                             String currentLanguage,
                                             List<CastMemberDto> currentCast) {
        String plot = currentSummary;
        Object year = currentYear;
        String country = currentCountry;
        String language = currentLanguage;
        List<CastMemberDto> cast = currentCast != null ? currentCast : Collections.emptyList();

        boolean needsPlot = plot == null || plot.isBlank() || plot.contains(PLACEHOLDER_PREFIX);
        boolean needsCast = cast.isEmpty();

        if ((!needsPlot && !needsCast) || title == null || title.isBlank()) {
            return new UpcomingMetadata(plot, year, country, language, cast);
        }

        try {
            String searchType = isMovie ? "movie" : "tv";
            List<Map<String, Object>> tmdbResults = tmdbService.search(title, searchType);
            if (tmdbResults != null && !tmdbResults.isEmpty()) {
                Map<String, Object> first = tmdbResults.getFirst();
                if (needsPlot) {
                    String overview = (String) first.get("overview");
                    if (overview != null && !overview.isBlank()) {
                        plot = overview;
                        needsPlot = false;
                    }
                }
                if (year == null) {
                    String d = (String) first.get(isMovie ? "release_date" : "first_air_date");
                    if (d != null && d.length() >= 4) {
                        year = d.substring(0, 4);
                    }
                }
                if (country == null || country.isBlank()) {
                    @SuppressWarnings("unchecked")
                    List<String> oc = (List<String>) first.get("origin_country");
                    if (oc != null && !oc.isEmpty()) {
                        country = oc.getFirst();
                    }
                }
                if (language == null || language.isBlank()) {
                    language = (String) first.get("original_language");
                }
                if (needsCast) {
                    Object tmdbIdObj = first.get("id");
                    if (tmdbIdObj instanceof Number) {
                        int tmdbId = ((Number) tmdbIdObj).intValue();
                        List<CastMemberDto> fetchedCast = tmdbService.getCast(tmdbId, searchType);
                        if (fetchedCast != null && !fetchedCast.isEmpty()) {
                            cast = fetchedCast;
                            needsCast = false;
                        }
                    }
                }
            }

            if ((needsPlot || needsCast) && !isMovie) {
                List<Map<String, Object>> tvmazeResults = tvMazeService.searchSeries(title);
                if (tvmazeResults != null && !tvmazeResults.isEmpty()) {
                    Map<String, Object> first = tvmazeResults.getFirst();
                    @SuppressWarnings("unchecked")
                    Map<String, Object> show = first.containsKey("show") ? (Map<String, Object>) first.get("show") : first;
                    if (show != null) {
                        if (needsPlot) {
                            String sSummary = (String) show.get("summary");
                            if (sSummary != null && !sSummary.isBlank()) {
                                String cleaned = sSummary.replaceAll("<[^>]*>", "").trim();
                                if (!cleaned.isBlank()) {
                                    plot = cleaned;
                                }
                            }
                        }
                        if (needsCast) {
                            Object tvmazeIdObj = show.get("id");
                            if (tvmazeIdObj instanceof Number) {
                                int tvmazeId = ((Number) tvmazeIdObj).intValue();
                                List<CastMemberDto> fetchedCast = tvMazeService.getShowCast(tvmazeId);
                                if (fetchedCast != null && !fetchedCast.isEmpty()) {
                                    cast = fetchedCast;
                                }
                            }
                        }
                    }
                }
            }

            persistAsync(upcomingIdStr, plot, cast);
        } catch (Exception e) {
            System.err.println("Upcoming metadata on-the-fly fetch error: " + e.getMessage());
        }

        return new UpcomingMetadata(plot, year, country, language, cast);
    }

    private void persistAsync(String upcomingIdStr, String plot, List<CastMemberDto> cast) {
        if (upcomingIdStr == null || upcomingIdStr.isBlank()) {
            return;
        }
        final String pToSave = (plot != null && !plot.isBlank() && !plot.contains(PLACEHOLDER_PREFIX)) ? plot : null;
        final List<CastMemberDto> cToSave = (cast != null && !cast.isEmpty()) ? cast : null;
        if (pToSave == null && cToSave == null) {
            return;
        }

        CompletableFuture.runAsync(() -> {
            try {
                UUID upcomingId = UUID.fromString(upcomingIdStr);
                String cJson = cToSave != null ? objectMapper.writeValueAsString(cToSave) : null;
                if (pToSave != null && cJson != null) {
                    jdbcTemplate.update(
                            "UPDATE Upcoming SET Summary = COALESCE(NULLIF(LTRIM(RTRIM(Summary)), ''), ?), CastData = COALESCE(NULLIF(LTRIM(RTRIM(CastData)), ''), ?) WHERE ID = ?",
                            pToSave, cJson, upcomingId);
                } else if (pToSave != null) {
                    jdbcTemplate.update(
                            "UPDATE Upcoming SET Summary = COALESCE(NULLIF(LTRIM(RTRIM(Summary)), ''), ?) WHERE ID = ?",
                            pToSave, upcomingId);
                } else if (cJson != null) {
                    jdbcTemplate.update(
                            "UPDATE Upcoming SET CastData = COALESCE(NULLIF(LTRIM(RTRIM(CastData)), ''), ?) WHERE ID = ?",
                            cJson, upcomingId);
                }
            } catch (Exception ignored) {
            }
        });
    }
}
