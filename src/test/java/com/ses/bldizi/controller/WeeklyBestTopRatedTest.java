package com.ses.bldizi.controller;

import com.ses.bldizi.model.VideoViewModel;
import com.ses.bldizi.repository.MovieRepository;
import com.ses.bldizi.repository.SeriesRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SuppressWarnings({"SqlResolve", "SqlNoDataSourceInspection"})
class WeeklyBestTopRatedTest {

    @Test
    void singleFiveStarVoteDoesNotBeatHighlyVotedSeries() {
        double oneFiveStar = WeeklyBestController.calculateBayesianScore(5.0, 1, 3.5, 5.0);
        double twentyHighVotes = WeeklyBestController.calculateBayesianScore(4.6, 20, 3.5, 5.0);
        assertTrue(twentyHighVotes > oneFiveStar,
                "Expected 4.6 with 20 votes (" + twentyHighVotes + ") > 5.0 with 1 vote (" + oneFiveStar + ")");
    }

    @Test
    void topRatedEndpointSortsByBayesianScoreAndFormatsRatingInfo() {
        SeriesRepository seriesRepo = mock(SeriesRepository.class);
        MovieRepository movieRepo = mock(MovieRepository.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);

        when(jdbc.queryForObject(contains("AVG(CAST(Rating AS FLOAT))"), eq(Double.class), eq(3.5)))
                .thenReturn(3.5);

        Map<String, Object> oneVote = new HashMap<>();
        oneVote.put("ID", UUID.randomUUID().toString());
        oneVote.put("name", "One Vote Show");
        oneVote.put("Country", "TH");
        oneVote.put("slug", "one-vote-show");
        oneVote.put("VoteCount", 1);
        oneVote.put("AvgRating", 5.0);

        Map<String, Object> manyVotes = new HashMap<>();
        manyVotes.put("ID", UUID.randomUUID().toString());
        manyVotes.put("name", "Beloved Show");
        manyVotes.put("Country", "KR");
        manyVotes.put("slug", "beloved-show");
        manyVotes.put("VoteCount", 25);
        manyVotes.put("AvgRating", 4.6);

        Map<String, Object> lowVotesLowRating = new HashMap<>();
        lowVotesLowRating.put("ID", UUID.randomUUID().toString());
        lowVotesLowRating.put("name", "Mixed Show");
        lowVotesLowRating.put("Country", "JP");
        lowVotesLowRating.put("slug", "mixed-show");
        lowVotesLowRating.put("VoteCount", 10);
        lowVotesLowRating.put("AvgRating", 3.2);

        when(jdbc.queryForList(contains("FROM Series s"))).thenReturn(List.of(oneVote, lowVotesLowRating, manyVotes));

        WeeklyBestController controller = new WeeklyBestController(seriesRepo, movieRepo, jdbc);
        ResponseEntity<List<VideoViewModel>> resp = controller.getTopRatedSeries();

        assertEquals(200, resp.getStatusCode().value());
        List<VideoViewModel> items = resp.getBody();
        assertNotNull(items);
        assertEquals(3, items.size());
        assertEquals("Beloved Show", items.get(0).getTitle());
        assertEquals("★ 4.6 (25 oy)", items.get(0).getInfo());
        assertEquals("One Vote Show", items.get(1).getTitle());
        assertEquals("★ 5.0 (1 oy)", items.get(1).getInfo());
        assertEquals("Mixed Show", items.get(2).getTitle());
    }
}
