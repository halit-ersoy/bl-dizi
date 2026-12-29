package com.ses.bldizi.controller;

import com.ses.bldizi.model.Person;
import com.ses.bldizi.repository.PersonRepository;
import com.ses.bldizi.service.AccountMaintenanceService;
import com.ses.bldizi.service.SystemSettingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AuthAccountDeletionAndRecoveryTest {

    private PersonRepository personRepository;
    private AuthController authController;

    @BeforeEach
    void setUp() {
        personRepository = mock(PersonRepository.class);
        authController = new AuthController(personRepository, mock(SystemSettingService.class));
    }

    @Test
    void deleteOwnAccountChecksPasswordAndClearsCookie() {
        UUID userId = UUID.randomUUID();
        Person user = Person.builder()
                .id(userId)
                .nickname("bob")
                .email("bob@example.com")
                .password("secret123")
                .build();
        when(personRepository.findUserIdByCookie("valid-cookie")).thenReturn(userId);
        when(personRepository.findById(userId)).thenReturn(Optional.of(user));

        ResponseEntity<?> wrong = authController.deleteOwnAccount(
                "valid-cookie",
                Map.of("password", "wrong"),
                new MockHttpServletRequest(),
                new MockHttpServletResponse()
        );
        assertEquals(403, wrong.getStatusCode().value());
        verify(personRepository, never()).softDeleteAccount(any(), any(), any(), anyInt());

        when(personRepository.softDeleteAccount(userId, "SELF", "Ara", PersonRepository.DEFAULT_RECOVERY_GRACE_DAYS))
                .thenReturn(Map.of("success", true, "graceDays", 3, "message", "ok"));

        MockHttpServletResponse okResp = new MockHttpServletResponse();
        ResponseEntity<?> ok = authController.deleteOwnAccount(
                "valid-cookie",
                Map.of("password", "secret123", "reason", "Ara"),
                new MockHttpServletRequest(),
                okResp
        );
        assertEquals(200, ok.getStatusCode().value());
        assertNotNull(okResp.getHeader(HttpHeaders.SET_COOKIE));
        assertTrue(okResp.getHeader(HttpHeaders.SET_COOKIE).contains("Max-Age=0"));
        verify(personRepository).softDeleteAccount(userId, "SELF", "Ara", 3);
    }

    @Test
    void loginHandlesRecoveryPromptAndExpiredDeletion() {
        Map<String, Object> recoveryMap = new HashMap<>();
        recoveryMap.put("success", false);
        recoveryMap.put("recoveryRequired", true);
        recoveryMap.put("recoveryToken", UUID.randomUUID().toString());
        recoveryMap.put("remainingSeconds", 120000L);
        when(personRepository.loginUser("bob", "secret123")).thenReturn(recoveryMap);

        ResponseEntity<?> recResp = authController.login(
                Map.of("usernameOrEmail", "bob", "password", "secret123"),
                new MockHttpServletRequest(),
                new MockHttpServletResponse()
        );
        assertEquals(200, recResp.getStatusCode().value());

        Map<String, Object> expiredMap = new HashMap<>();
        expiredMap.put("success", false);
        expiredMap.put("accountDeleted", true);
        expiredMap.put("message", "Süre doldu");
        when(personRepository.loginUser("bob", "secret123")).thenReturn(expiredMap);

        ResponseEntity<?> expResp = authController.login(
                Map.of("usernameOrEmail", "bob", "password", "secret123"),
                new MockHttpServletRequest(),
                new MockHttpServletResponse()
        );
        assertEquals(403, expResp.getStatusCode().value());
    }

    @Test
    void recoverAccountSetsCookieWithBldiziPlatform() {
        String token = UUID.randomUUID().toString();
        String newCookie = UUID.randomUUID().toString();
        when(personRepository.recoverAccountByToken(token, "bldizi"))
                .thenReturn(Map.of("success", true, "nickname", "bob", "cookie", newCookie, "message", "ok"));

        MockHttpServletResponse resp = new MockHttpServletResponse();
        ResponseEntity<?> res = authController.recoverAccount(
                Map.of("recoveryToken", token),
                new MockHttpServletRequest(),
                resp
        );
        assertEquals(200, res.getStatusCode().value());
        String setCookie = resp.getHeader(HttpHeaders.SET_COOKIE);
        assertNotNull(setCookie);
        assertTrue(setCookie.contains("wdiAuth=" + newCookie));

        when(personRepository.recoverAccountByToken("bad", "bldizi"))
                .thenReturn(Map.of("success", false, "message", "bad"));
        ResponseEntity<?> fail = authController.recoverAccount(
                Map.of("recoveryToken", "bad"),
                new MockHttpServletRequest(),
                new MockHttpServletResponse()
        );
        assertEquals(400, fail.getStatusCode().value());
    }

    @Test
    void accountMaintenanceServiceFinalizesExpiredAccounts() {
        when(personRepository.finalizeExpiredDeletedAccounts()).thenReturn(1);
        new AccountMaintenanceService(personRepository).finalizeExpiredDeletedAccounts();
        verify(personRepository).finalizeExpiredDeletedAccounts();
    }
}
