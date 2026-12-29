package com.ses.bldizi.controller;

import com.ses.bldizi.model.VideoViewModel;
import com.ses.bldizi.repository.MovieRepository;
import com.ses.bldizi.repository.SeriesRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.*;

@RestController
@RequestMapping("/api/weekly-best")
@SuppressWarnings({"SqlResolve", "SqlNoDataSourceInspection"})
public class WeeklyBestController {

    public static final double DEFAULT_GLOBAL_MEAN = 3.5;
    public static final double MIN_VOTES_THRESHOLD = 5.0;

    private final SeriesRepository seriesRepository;
    private final MovieRepository movieRepository;
    private final JdbcTemplate jdbcTemplate;

    public WeeklyBestController(SeriesRepository seriesRepository,
                                MovieRepository movieRepository,
                                JdbcTemplate jdbcTemplate) {
        this.seriesRepository = seriesRepository;
        this.movieRepository = movieRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping("/tv")
    public ResponseEntity<List<VideoViewModel>> getWeeklyBestSeries() {
        return ResponseEntity.ok(seriesRepository.findTop6BlSeriesByViews());
    }

    @GetMapping("/movies")
    public ResponseEntity<List<VideoViewModel>> getWeeklyBestMovies() {
        return ResponseEntity.ok(movieRepository.findTop6BlMoviesByViews());
    }

    @GetMapping("/top-rated/tv")
    public ResponseEntity<List<VideoViewModel>> getTopRatedSeries() {
        return ResponseEntity.ok(findTopRatedItems(false));
    }

    @GetMapping("/top-rated/movies")
    public ResponseEntity<List<VideoViewModel>> getTopRatedMovies() {
        return ResponseEntity.ok(findTopRatedItems(true));
    }

    /**
     * IMDb-style Bayesian weighted rating so a single 5-star vote cannot outrank
     * well-voted highly-rated titles:
     * score = (v / (v + m)) * R + (m / (v + m)) * C
     */
    public static double calculateBayesianScore(double averageRating, int voteCount, double globalMean, double minVotes) {
        if (voteCount <= 0) {
            return globalMean;
        }
        return (voteCount / (voteCount + minVotes)) * averageRating
                + (minVotes / (voteCount + minVotes)) * globalMean;
    }

    private List<VideoViewModel> findTopRatedItems(boolean isMovie) {
        try {
            Double globalMeanObj = jdbcTemplate.queryForObject(
                    "SELECT COALESCE(AVG(CAST(Rating AS FLOAT)), ?) FROM BLDizi_SeriesRating",
                    Double.class, DEFAULT_GLOBAL_MEAN);
            double globalMean = (globalMeanObj != null && globalMeanObj > 0) ? globalMeanObj : DEFAULT_GLOBAL_MEAN;

            String sql = isMovie
                    ? """
                        SELECT m.ID, m.name, m.Country, m.slug,
                               R.VoteCount, R.AvgRating
                        FROM Movie m
                        INNER JOIN (
                            SELECT SeriesId AS ContentId,
                                   COUNT(*) AS VoteCount,
                                   AVG(CAST(Rating AS FLOAT)) AS AvgRating
                            FROM BLDizi_SeriesRating
                            GROUP BY SeriesId
                        ) R ON m.ID = R.ContentId
                        WHERE (m.IsHidden = 0 OR m.IsHidden IS NULL)
                          AND (m.MovieType IN ('BL', 'GL') OR m.isBl = 1 OR EXISTS (SELECT 1 FROM MovieCategories mc WHERE mc.MovieID = m.ID AND mc.CategoryID IN (52, 63)))
                        """
                    : """
                        SELECT s.ID, s.name, s.Country, s.slug,
                               R.VoteCount, R.AvgRating
                        FROM Series s
                        INNER JOIN (
                            SELECT SeriesId AS ContentId,
                                   COUNT(*) AS VoteCount,
                                   AVG(CAST(Rating AS FLOAT)) AS AvgRating
                            FROM BLDizi_SeriesRating
                            GROUP BY SeriesId
                        ) R ON s.ID = R.ContentId
                        WHERE (s.IsHidden = 0 OR s.IsHidden IS NULL)
                          AND (s.SeriesType IN ('BL', 'GL') OR s.isBl = 1 OR EXISTS (SELECT 1 FROM SeriesCategories sc WHERE sc.SeriesID = s.ID AND sc.CategoryID IN (52, 63)))
                        """;

            List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql);
            List<ScoredEntry> scored = new ArrayList<>();
            for (Map<String, Object> row : rows) {
                Object idObj = row.get("ID");
                if (idObj == null) continue;
                String idStr = idObj.toString();
                String name = row.get("name") != null ? row.get("name").toString() : "";
                String country = row.get("Country") != null ? row.get("Country").toString() : "th";
                String slug = row.get("slug") != null ? row.get("slug").toString() : null;
                int voteCount = row.get("VoteCount") instanceof Number n ? n.intValue() : 0;
                double avgRating = row.get("AvgRating") instanceof Number n ? n.doubleValue() : 0.0;
                if (voteCount <= 0) continue;

                double weightedScore = calculateBayesianScore(avgRating, voteCount, globalMean, MIN_VOTES_THRESHOLD);
                String videoUrl = (slug != null && !slug.isBlank()) ? "/" + slug : "/" + idStr;
                String info = String.format(Locale.US, "★ %.1f (%d oy)", avgRating, voteCount);

                VideoViewModel vm = VideoViewModel.builder()
                        .id(idStr)
                        .title(name)
                        .info(info)
                        .thumbnailUrl("/media/image/" + idStr + "?v=2")
                        .videoUrl(videoUrl)
                        .country(country.toLowerCase(Locale.ROOT))
                        .build();
                scored.add(new ScoredEntry(vm, weightedScore, voteCount, avgRating, name));
            }

            scored.sort(Comparator
                    .comparingDouble(ScoredEntry::weightedScore).reversed()
                    .thenComparing(Comparator.comparingInt(ScoredEntry::voteCount).reversed())
                    .thenComparing(Comparator.comparingDouble(ScoredEntry::avgRating).reversed())
                    .thenComparing(ScoredEntry::name, String.CASE_INSENSITIVE_ORDER));

            return scored.stream()
                    .limit(6)
                    .map(ScoredEntry::viewModel)
                    .toList();
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    private record ScoredEntry(
            VideoViewModel viewModel,
            double weightedScore,
            int voteCount,
            double avgRating,
            String name
    ) {}
}
