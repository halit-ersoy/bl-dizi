package com.ses.bldizi.controller;

import com.ses.bldizi.repository.MovieRepository;
import com.ses.bldizi.repository.SeriesRepository;
import com.ses.bldizi.service.SystemSettingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.ResponseBody;

import java.util.Map;
import java.util.UUID;

@Controller
@SuppressWarnings({"SqlResolve", "SqlNoDataSourceInspection"})
public class HomeController {

    @Autowired
    private SystemSettingService systemSettingService;

    @Autowired
    private SeriesRepository seriesRepository;

    @Autowired
    private MovieRepository movieRepository;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    @GetMapping({"/", "/yakinda", "/coming-soon"})
    public ResponseEntity<Resource> getComingSoonPage() {
        return renderHtml("static/index.html");
    }

    @GetMapping("/maintenance")
    public ResponseEntity<?> getMaintenancePage() {
        if (!systemSettingService.isMaintenanceMode()) {
            return ResponseEntity.status(HttpStatus.FOUND)
                    .header(HttpHeaders.LOCATION, "/")
                    .build();
        }
        return renderHtml("static/maintenance.html");
    }

    @GetMapping("/about")
    public ResponseEntity<Resource> getAboutPage() {
        return renderHtml("static/about/html/about.html");
    }

    @GetMapping("/privacy_policy")
    public ResponseEntity<Resource> getPrivacyPolicyPage() {
        return renderHtml("static/privacy_policy/html/privacy_policy.html");
    }

    @GetMapping("/terms_of_use")
    public ResponseEntity<Resource> getTermsOfUsePage() {
        return renderHtml("static/terms_of_use/html/terms_of_use.html");
    }

    @GetMapping("/sss")
    public ResponseEntity<Resource> getFaqPage() {
        return renderHtml("static/sss/html/sss.html");
    }

    @GetMapping("/profile")
    public ResponseEntity<Resource> getProfilePage() {
        return renderHtml("static/profile/html/profile.html");
    }

    @GetMapping("/settings")
    public ResponseEntity<Resource> getSettingsPage() {
        return renderHtml("static/settings/html/settings.html");
    }

    @GetMapping(value = "/sw.js")
    @ResponseBody
    public ResponseEntity<Resource> getServiceWorker() {
        Resource swResource = new ClassPathResource("static/sw.js");
        if (!swResource.exists()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, "application/javascript; charset=UTF-8")
                .header(HttpHeaders.CACHE_CONTROL, "no-cache, no-store, must-revalidate")
                .header("Service-Worker-Allowed", "/")
                .body(swResource);
    }

    @GetMapping("/history")
    public ResponseEntity<Resource> getHistoryPage() {
        return renderHtml("static/history/html/history.html");
    }

    @GetMapping({"/favorites", "/favorilerim"})
    public ResponseEntity<Resource> getFavoritesPage() {
        return renderHtml("static/favorites/html/favorites.html");
    }

    @GetMapping({"/takvim", "/calendar"})
    public ResponseEntity<Resource> getCalendarPage() {
        return renderHtml("static/calendar/html/calendar.html");
    }

    @GetMapping({"/filmler", "/diziler"})
    public ResponseEntity<Resource> getCategoryPage() {
        return renderHtml("static/category/html/category.html");
    }

    @GetMapping("/watch")
    public ResponseEntity<Resource> getWatchPage() {
        return renderHtml("static/watch/html/watch.html");
    }

        @GetMapping({"/series/{slug}", "/dizi/{slug}", "/program/{slug}"})
    public ResponseEntity<Resource> seriesPageDirect(@PathVariable("slug") String slug) {
        return renderHtml("static/series/html/series.html");
    }

    @GetMapping("/{slug:[a-zA-Z0-9-’']+}")
    public ResponseEntity<Resource> watchPageBySlug(@PathVariable("slug") String slug) {
        // Check if slug or UUID is a Series -> serve dedicated series details page
        Map<String, Object> seriesMatch = seriesRepository.findSeriesBySlug(slug);
        if (seriesMatch == null) {
            try {
                UUID sId = UUID.fromString(slug);
                seriesMatch = seriesRepository.findSeriesDetails(sId);
            } catch (Exception ignored) {
            }
        }
        if (seriesMatch != null) {
            return renderHtml("static/series/html/series.html");
        }

        boolean isValid = seriesRepository.isValidSlug(slug) || movieRepository.isValidSlug(slug);
        if (!isValid) {
            try {
                UUID id = UUID.fromString(slug);
                isValid = seriesRepository.findEpisodeDetails(id) != null
                        || seriesRepository.findSeriesDetails(id) != null
                        || movieRepository.findMovieDetails(id) != null;
            } catch (Exception ignored) {
            }
        }

        if (!isValid && jdbcTemplate != null) {
            try {
                Integer count = jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM Upcoming WHERE (Slug = ? OR Name = ? OR LOWER(REPLACE(REPLACE(Name, ' ', '-'), '''', '')) = ? OR TRY_CAST(ID AS NVARCHAR(50)) = ?) AND (isBl = 1 OR Genre IN ('BL', 'GL'))",
                        Integer.class, slug, slug, slug.toLowerCase(), slug);
                if (count != null && count > 0) {
                    isValid = true;
                }
            } catch (Exception ignored) {
            }
        }

        if (!isValid) {
            Resource notFoundPage = new ClassPathResource("static/error/html/error.html");
            if (notFoundPage.exists()) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .header(HttpHeaders.CONTENT_TYPE, MediaType.TEXT_HTML_VALUE)
                        .body(notFoundPage);
            }
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }

        return renderHtml("static/watch/html/watch.html");
    }

    private ResponseEntity<Resource> renderHtml(String classpathLocation) {
        try {
            Resource htmlPage = new ClassPathResource(classpathLocation);
            if (!htmlPage.exists()) {
                return ResponseEntity.notFound().build();
            }
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.TEXT_HTML_VALUE + ";charset=UTF-8")
                    .body(htmlPage);
        } catch (Exception e) {
            return ResponseEntity.status(500).build();
        }
    }

    @GetMapping("/api/status")
    @ResponseBody
    public Map<String, Object> getStatus() {
        return Map.of(
                "site", "bldizi.com",
                "maintenance", systemSettingService.isMaintenanceMode(),
                "status", systemSettingService.isMaintenanceMode() ? "maintenance" : "online",
                "theme", "pink",
                "version", "1.0.0"
        );
    }
}
