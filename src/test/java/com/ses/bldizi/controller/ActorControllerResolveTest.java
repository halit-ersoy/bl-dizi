package com.ses.bldizi.controller;

import com.ses.bldizi.model.Actor;
import com.ses.bldizi.repository.ActorRepository;
import com.ses.bldizi.service.TmdbService;
import com.ses.bldizi.service.TranslationService;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ActorControllerResolveTest {

    @Test
    void resolveActorFindsOrCreatesFetchesTmdbAndTranslatesBiographyToTurkish() {
        ActorRepository actorRepo = mock(ActorRepository.class);
        TmdbService tmdb = mock(TmdbService.class);
        TranslationService translation = mock(TranslationService.class);

        UUID actorId = UUID.randomUUID();
        Actor actor = new Actor();
        actor.setId(actorId);
        actor.setName("Jo Chan-hyun");
        actor.setTmdbId(998877);

        when(actorRepo.findOrCreateActor("Jo Chan-hyun", "https://image.tmdb.org/p.jpg", 998877, null))
                .thenReturn(actorId);
        when(actorRepo.findById(actorId)).thenReturn(actor);
        when(tmdb.getPersonDetails(998877)).thenReturn(Map.of(
                "name", "Jo Chan-hyun",
                "biography", "Jo Chan-hyun is a South Korean actor.",
                "birthday", "1998-05-10",
                "place_of_birth", "Seoul, South Korea",
                "known_for_department", "Acting",
                "gender", 2
        ));
        when(translation.translateToTurkish("Jo Chan-hyun is a South Korean actor."))
                .thenReturn("Jo Chan-hyun, Güney Koreli bir oyuncudur.");
        when(translation.isAlreadyTurkish("Jo Chan-hyun, Güney Koreli bir oyuncudur.")).thenReturn(true);
        when(actorRepo.getMoviesForActor(actorId)).thenReturn(Collections.emptyList());
        when(actorRepo.getSeriesForActor(actorId)).thenReturn(Collections.emptyList());

        ActorController controller = new ActorController(actorRepo, tmdb, translation);
        ResponseEntity<Map<String, Object>> resp = controller.resolveActor("Jo Chan-hyun", 998877, null, "https://image.tmdb.org/p.jpg");

        assertEquals(200, resp.getStatusCode().value());
        assertNotNull(resp.getBody());
        assertEquals("Jo Chan-hyun, Güney Koreli bir oyuncudur.", resp.getBody().get("biography"));
        assertEquals("1998-05-10", resp.getBody().get("birthday"));
        assertEquals("Seoul, South Korea", resp.getBody().get("placeOfBirth"));
        assertEquals("Oyunculuk", resp.getBody().get("knownFor"));
        verify(actorRepo).updateActorDetails(actorId, "Jo Chan-hyun, Güney Koreli bir oyuncudur.", "1998-05-10", null, "Seoul, South Korea", "Oyunculuk", 2);
    }

    @Test
    void resolveActorReturnsBadRequestWhenNoIdentifiersProvided() {
        ActorController controller = new ActorController(
                mock(ActorRepository.class),
                mock(TmdbService.class),
                mock(TranslationService.class));
        ResponseEntity<Map<String, Object>> resp = controller.resolveActor("  ", null, null, null);
        assertEquals(400, resp.getStatusCode().value());
    }
}
