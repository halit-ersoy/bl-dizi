package com.ses.bldizi.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ses.bldizi.model.Person;
import com.ses.bldizi.repository.PersonRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WhatsAppAlertServiceTest {

    private static class RecordingAlertService extends WhatsAppAlertService {
        final List<String[]> sent = new ArrayList<>();
        AiSummary nextAi;

        RecordingAlertService(PersonRepository personRepository, JdbcTemplate jdbcTemplate) {
            super("http://127.0.0.1:1", "dummy-key", "ekip", "dummy-gemini", "gemini-3.5-flash-lite",
                    personRepository, jdbcTemplate, new ObjectMapper());
        }

        @Override
        protected AiSummary callGeminiJson(String systemPrompt, String userContent) {
            return nextAi;
        }

        @Override
        protected void dispatchNotify(String level, String title, String message, String groupAlias) {
            sent.add(new String[]{level, title, message, groupAlias});
        }
    }

    @Test
    void sendsAiSummarizedCommentWithoutVerbatimRawText() {
        UUID uid = UUID.randomUUID();
        Person user = new Person();
        user.setId(uid);
        user.setNickname("Deniz");
        user.setRole("USER");

        PersonRepository personRepo = mock(PersonRepository.class);
        when(personRepo.findById(uid)).thenReturn(Optional.of(user));

        RecordingAlertService svc = new RecordingAlertService(personRepo, null);
        svc.nextAi = new WhatsAppAlertService.AiSummary(
                true,
                "Çeviri Talebi",
                "Kullanıcı yeni bölümün ne zaman yükleneceğini soruyor."
        );

        svc.handleCommentAlert(uid, null, null, "Admin yeni bolum ne zaman gelecek raw987?");

        assertEquals(1, svc.sent.size());
        assertEquals("INFO", svc.sent.get(0)[0]);
        assertTrue(svc.sent.get(0)[1].contains("BLDizi"));
        assertTrue(svc.sent.get(0)[2].contains("Deniz"));
        assertFalse(svc.sent.get(0)[2].contains("raw987"));
        assertEquals("ekip", svc.sent.get(0)[3]);
    }

    @Test
    void userReportUsesSafeFallbackWhenAiUnavailable() {
        UUID repId = UUID.randomUUID();
        Person reporter = new Person();
        reporter.setId(repId);
        reporter.setNickname("Ece");
        reporter.setRole("USER");

        PersonRepository personRepo = mock(PersonRepository.class);
        when(personRepo.findById(repId)).thenReturn(Optional.of(reporter));

        RecordingAlertService svc = new RecordingAlertService(personRepo, null);
        svc.nextAi = null;

        svc.handleUserReportAlert(repId, "Spammer", "Spam", "raw-spam-link-xyz");

        assertEquals(1, svc.sent.size());
        assertEquals("WARNING", svc.sent.get(0)[0]);
        assertTrue(svc.sent.get(0)[2].contains("Ece"));
        assertTrue(svc.sent.get(0)[2].contains("Spammer"));
        assertFalse(svc.sent.get(0)[2].contains("raw-spam-link-xyz"));
        assertEquals("ekip", svc.sent.get(0)[3]);
    }
}
