package com.ses.bldizi.controller;

import com.ses.bldizi.model.CastMemberDto;
import com.ses.bldizi.model.EpisodeViewModel;
import com.ses.bldizi.model.PageResponse;
import com.ses.bldizi.model.VideoViewModel;
import com.ses.bldizi.repository.ActorRepository;
import com.ses.bldizi.repository.SeriesRepository;
import com.ses.bldizi.service.UpcomingMetadataService;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping({"/api/series", "/api/soapoperas"})
@SuppressWarnings({"SqlResolve", "SqlNoDataSourceInspection"})
public class SeriesController {

    private final SeriesRepository seriesRepository;
    private final ActorRepository actorRepository;
    private final UpcomingMetadataService upcomingMetadataService;
    private final JdbcTemplate jdbcTemplate;

    public SeriesController(SeriesRepository seriesRepository,
                            ActorRepository actorRepository,
                            UpcomingMetadataService upcomingMetadataService,
                            JdbcTemplate jdbcTemplate) {
        this.seriesRepository = seriesRepository;
        this.actorRepository = actorRepository;
        this.upcomingMetadataService = upcomingMetadataService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping("/recent")
    public ResponseEntity<PageResponse<VideoViewModel>> getRecentSeriesPaged(
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "size", defaultValue = "18") int size) {

        int offset = Math.max(0, (page - 1) * size);
        List<VideoViewModel> series = seriesRepository.findRecentSeriesPaged(offset, size);
        int totalElements = seriesRepository.countAllSeries();
        int totalPages = (int) Math.ceil((double) totalElements / size);

        return ResponseEntity.ok(new PageResponse<>(series, totalPages, page, totalElements));
    }

    @GetMapping("/search")
    public ResponseEntity<PageResponse<VideoViewModel>> searchSeriesPaged(
            @RequestParam(value = "query", defaultValue = "") String query,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "size", defaultValue = "18") int size) {

        if (query == null || query.trim().isEmpty()) {
            return getRecentSeriesPaged(page, size);
        }

        int offset = Math.max(0, (page - 1) * size);
        List<VideoViewModel> series = seriesRepository.searchSeriesPaged(query, offset, size);
        int totalElements = seriesRepository.countSeriesBySearch(query);
        int totalPages = (int) Math.ceil((double) totalElements / size);

        return ResponseEntity.ok(new PageResponse<>(series, totalPages, page, totalElements));
    }

    @GetMapping("/filter")
    public ResponseEntity<PageResponse<VideoViewModel>> filterSeriesPaged(
            @RequestParam(value = "subType", defaultValue = "all") String subType,
            @RequestParam(value = "categoryId", required = false) Integer categoryId,
            @RequestParam(value = "finalStatus", required = false) Integer finalStatus,
            @RequestParam(value = "year", required = false) Integer year,
            @RequestParam(value = "country", required = false) String country,
            @RequestParam(value = "sort", defaultValue = "newest") String sort,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "size", defaultValue = "18") int size) {

        int offset = Math.max(0, (page - 1) * size);
        List<VideoViewModel> filteredSeries = seriesRepository.findSeriesWithFilters(
                subType, categoryId, finalStatus, year, country, sort, offset, size);
        int totalElements = seriesRepository.countSeriesWithFilters(
                subType, categoryId, finalStatus, year, country);
        int totalPages = (int) Math.ceil((double) totalElements / size);

        return ResponseEntity.ok(new PageResponse<>(filteredSeries, totalPages, page, totalElements));
    }

    @GetMapping("/{id}/episodes")
    public ResponseEntity<List<EpisodeViewModel>> getEpisodes(@PathVariable("id") UUID id) {
        return ResponseEntity.ok(seriesRepository.findEpisodesBySeriesId(id));
    }

    @GetMapping("/episode/{id}/parent")
    public ResponseEntity<Map<String, Object>> getParentSeries(@PathVariable("id") UUID episodeId) {
        Map<String, Object> series = seriesRepository.findSeriesByEpisodeId(episodeId);
        if (series == null) {
            return ResponseEntity.notFound().build();
        }
        Map<String, Object> resp = new HashMap<>(series);
        if (resp.containsKey("ID")) {
            resp.put("id", resp.get("ID"));
        }
        return ResponseEntity.ok(resp);
    }

    @GetMapping({ "/{idOrSlug}/details", "/details" })
    public ResponseEntity<Map<String, Object>> getSeriesDetails(
            @PathVariable(value = "idOrSlug", required = false) String idOrSlugPath,
            @RequestParam(value = "id", required = false) String idParam,
            @RequestParam(value = "slug", required = false) String slugParam) {

        String identifier = (idOrSlugPath != null && !idOrSlugPath.isBlank()) ? idOrSlugPath.trim() : null;
        if (identifier == null) {
            identifier = (slugParam != null && !slugParam.isBlank()) ? slugParam.trim() : (idParam != null ? idParam.trim() : null);
        }
        if (identifier == null || identifier.isBlank()) {
            return ResponseEntity.badRequest().build();
        }

        Map<String, Object> series = null;
        UUID uid = null;
        try {
            uid = UUID.fromString(identifier);
            series = seriesRepository.findSeriesDetails(uid);
        } catch (IllegalArgumentException ignored) {
        }

        if (series == null) {
            series = seriesRepository.findSeriesBySlug(identifier);
            if (series != null && series.get("ID") != null) {
                try {
                    uid = UUID.fromString(series.get("ID").toString());
                } catch (Exception ignored) {
                }
            }
        }

        if (series == null) {
            try {
                List<Map<String, Object>> upcomings = jdbcTemplate.queryForList(
                        "SELECT TOP 1 * FROM Upcoming WHERE (ID = TRY_CAST(? AS UNIQUEIDENTIFIER) OR Slug = ? OR Name = ? OR LOWER(REPLACE(REPLACE(Name, ' ', '-'), '''', '')) = ?) AND (isBl = 1 OR Genre IN ('BL', 'GL'))",
                        identifier, identifier, identifier, identifier.toLowerCase());
                if (!upcomings.isEmpty()) {
                    Map<String, Object> u = upcomings.getFirst();
                    Object refIdObj = u.get("ReferenceId");
                    if (refIdObj != null) {
                        try {
                            UUID refId = UUID.fromString(refIdObj.toString());
                            Map<String, Object> refSeries = seriesRepository.findSeriesDetails(refId);
                            if (refSeries != null) {
                                series = refSeries;
                                uid = refId;
                            } else {
                                Map<String, Object> ep = seriesRepository.findEpisodeDetails(refId);
                                if (ep != null && ep.get("SeriesId") != null) {
                                    UUID parentSeriesId = UUID.fromString(ep.get("SeriesId").toString());
                                    Map<String, Object> parentSeries = seriesRepository.findSeriesDetails(parentSeriesId);
                                    if (parentSeries != null) {
                                        series = parentSeries;
                                        uid = parentSeriesId;
                                    }
                                }
                            }
                        } catch (Exception ignored) {}
                    }
                    if (series == null) {
                        String uTitle = (String) u.get("name");
                        if (uTitle != null && !uTitle.isBlank()) {
                            try {
                                String sId = jdbcTemplate.queryForObject(
                                        "SELECT TOP 1 CAST(ID AS NVARCHAR(36)) FROM Series WHERE Name = ?",
                                        String.class, uTitle);
                                if (sId != null) {
                                    UUID foundId = UUID.fromString(sId);
                                    Map<String, Object> foundSeries = seriesRepository.findSeriesDetails(foundId);
                                    if (foundSeries != null) {
                                        series = foundSeries;
                                        uid = foundId;
                                    }
                                }
                            } catch (Exception ignored) {}
                        }
                    }
                    if (series == null) {
                        String upcomingIdStr = u.get("ID") != null ? u.get("ID").toString() : "";
                        String uTitle = (String) u.get("name");
                        String uSummary = (String) u.get("Summary");
                        String uCountry = (String) u.get("Country");
                        String uLanguage = (String) u.get("Language");
                        List<CastMemberDto> uCast = upcomingMetadataService.parseCastData(u.get("CastData"));

                        UpcomingMetadataService.UpcomingMetadata enriched = upcomingMetadataService.enrichAndPersist(
                                upcomingIdStr, uTitle, false, uSummary, u.get("ReleaseYear"), uCountry, uLanguage, uCast);
                        uSummary = enriched.summary();
                        uCountry = enriched.country();
                        uLanguage = enriched.language();
                        uCast = enriched.cast();

                        if (uSummary == null || uSummary.isBlank()) {
                            uSummary = "Bu yapım çok yakında BLD platformunda yayınlanacaktır. Yayın tarihini ve geri sayımı takip edebilirsiniz.";
                        }
                        String uGenre = (String) u.get("Genre");
                        Map<String, Object> response = new HashMap<>();
                        response.put("id", upcomingIdStr);
                        response.put("name", uTitle);
                        response.put("title", uTitle);
                        response.put("summary", uSummary);
                        response.put("category", (uGenre != null && !uGenre.isBlank()) ? uGenre : "Dizi");
                        response.put("language", uLanguage);
                        response.put("country", uCountry);
                        response.put("seriesType", (uGenre != null && !uGenre.isBlank() && !uGenre.equalsIgnoreCase("Normal")) ? uGenre : "Dizi");
                        response.put("finalStatus", 0);
                        response.put("slug", (u.get("Slug") != null && !u.get("Slug").toString().isBlank()) ? u.get("Slug").toString() : upcomingIdStr);
                        response.put("uploadDate", u.get("datetime"));
                        response.put("totalEpisodes", 0);
                        response.put("posterUrl", "/media/image/" + upcomingIdStr);
                        response.put("backdropUrl", "/media/image/" + upcomingIdStr);
                        response.put("episodes", Collections.emptyList());
                        response.put("cast", uCast != null ? uCast : Collections.emptyList());
                        response.put("isUpcoming", true);
                        return ResponseEntity.ok(response);
                    }
                }
            } catch (Exception ignored) {}
        }

        if (series == null) {
            return ResponseEntity.notFound().build();
        }

        List<EpisodeViewModel> episodes = (uid != null) ? seriesRepository.findEpisodesBySeriesId(uid) : Collections.emptyList();
        List<CastMemberDto> cast = (uid != null) ? actorRepository.getCastForSeries(uid) : Collections.emptyList();

        Map<String, Object> response = new HashMap<>();
        String seriesIdStr = (uid != null) ? uid.toString() : (series.get("ID") != null ? series.get("ID").toString() : "");
        response.put("id", seriesIdStr);
        response.put("name", series.get("name"));
        response.put("title", series.get("name"));
        String summary = upcomingMetadataService.ensureTurkishAndPersistForSeries(uid, (String) series.get("Summary"));
        response.put("summary", summary);
        response.put("category", series.get("Category"));
        response.put("language", series.get("Language"));
        response.put("country", series.get("Country"));
        response.put("seriesType", series.get("SeriesType") != null ? series.get("SeriesType") : "BL");
        response.put("finalStatus", series.get("finalStatus"));
        response.put("slug", series.get("slug"));
        response.put("uploadDate", series.get("uploadDate"));
        response.put("totalEpisodes", episodes != null ? episodes.size() : 0);
        response.put("posterUrl", "/media/image/" + seriesIdStr);
        response.put("backdropUrl", "/media/image/" + seriesIdStr);
        response.put("episodes", episodes != null ? episodes : Collections.emptyList());
        response.put("cast", cast != null ? cast : Collections.emptyList());

        if (episodes != null && !episodes.isEmpty()) {
            EpisodeViewModel firstEp = episodes.getFirst();
            response.put("firstEpisodeUrl", (firstEp.getSlug() != null && !firstEp.getSlug().isBlank()) ? "/" + firstEp.getSlug() : "/" + firstEp.getId());
            EpisodeViewModel lastEp = episodes.getLast();
            response.put("lastEpisodeUrl", (lastEp.getSlug() != null && !lastEp.getSlug().isBlank()) ? "/" + lastEp.getSlug() : "/" + lastEp.getId());
        }

        return ResponseEntity.ok(response);
    }
}
