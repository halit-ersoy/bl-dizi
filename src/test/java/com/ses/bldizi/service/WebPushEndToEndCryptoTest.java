package com.ses.bldizi.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ses.bldizi.config.WebPushConfig;
import com.ses.bldizi.exception.PushSubscriptionExpiredException;
import com.ses.bldizi.exception.PushTemporaryException;
import com.ses.bldizi.model.PushPreferences;
import com.ses.bldizi.model.PushSubscription;
import com.ses.bldizi.repository.PushSubscriptionRepository;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import nl.martijndwars.webpush.Utils;
import org.bouncycastle.jce.interfaces.ECPrivateKey;
import org.bouncycastle.jce.interfaces.ECPublicKey;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.Security;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WebPushEndToEndCryptoTest {

    private HttpServer server;
    private int serverStatus = 201;
    private final AtomicReference<String> capturedMethod = new AtomicReference<>();
    private final AtomicReference<Headers> capturedHeaders = new AtomicReference<>();
    private final AtomicReference<byte[]> capturedBody = new AtomicReference<>();

    private String vapidPublicKey;
    private String vapidPrivateKey;
    private String clientP256dh;
    private String clientAuth;

    @BeforeAll
    static void registerBouncyCastle() {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        KeyPairGenerator keyGen = KeyPairGenerator.getInstance("EC", "BC");
        keyGen.initialize(new ECGenParameterSpec("secp256r1"));

        KeyPair vapidPair = keyGen.generateKeyPair();
        vapidPublicKey = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(Utils.encode((ECPublicKey) vapidPair.getPublic()));
        vapidPrivateKey = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(Utils.encode((ECPrivateKey) vapidPair.getPrivate()));

        KeyPair clientPair = keyGen.generateKeyPair();
        clientP256dh = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(Utils.encode((ECPublicKey) clientPair.getPublic()));
        byte[] authBytes = new byte[16];
        new SecureRandom().nextBytes(authBytes);
        clientAuth = Base64.getUrlEncoder().withoutPadding().encodeToString(authBytes);

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/fcm/send/bld-sub", exchange -> {
            capturedMethod.set(exchange.getRequestMethod());
            capturedHeaders.set(exchange.getRequestHeaders());
            capturedBody.set(exchange.getRequestBody().readAllBytes());
            exchange.sendResponseHeaders(serverStatus, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    private WebPushConfig createConfig() {
        WebPushConfig config = new WebPushConfig();
        ReflectionTestUtils.setField(config, "publicKey", vapidPublicKey);
        ReflectionTestUtils.setField(config, "privateKey", vapidPrivateKey);
        ReflectionTestUtils.setField(config, "subject", "mailto:admin@bldizi.com");
        ReflectionTestUtils.setField(config, "enabled", true);
        return config;
    }

    private WebPushClientService createLocalClientService(WebPushConfig config) {
        return new WebPushClientService(config) {
            @Override
            public void validateEndpoint(String endpoint) {
                assertNotNull(endpoint);
                assertTrue(endpoint.startsWith("http://127.0.0.1:"));
            }
        };
    }

    @Test
    void realCryptoAndHttpDispatch_SendsUrgencyHighTtl86400AndEncryptedBody() {
        WebPushConfig config = createConfig();
        WebPushClientService clientService = createLocalClientService(config);
        String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/fcm/send/bld-sub";

        assertDoesNotThrow(() ->
                clientService.sendPush(endpoint, clientP256dh, clientAuth, "{\"title\":\"Stayberry\",\"body\":\"BLD Mesaji\"}", 86400));

        assertEquals("POST", capturedMethod.get());
        Headers headers = capturedHeaders.get();
        assertNotNull(headers);
        assertEquals("86400", headers.getFirst("TTL"));
        assertEquals("high", headers.getFirst("Urgency"));
        assertEquals("aes128gcm", headers.getFirst("Content-Encoding"));

        String authHeader = headers.getFirst("Authorization");
        assertNotNull(authHeader);
        assertTrue(authHeader.toLowerCase().startsWith("vapid "));

        byte[] ciphertext = capturedBody.get();
        assertNotNull(ciphertext);
        assertTrue(ciphertext.length > 0);
        assertFalse(new String(ciphertext, StandardCharsets.UTF_8).contains("BLD Mesaji"));
    }

    @Test
    void sendPushAsync_DispatchesEncryptedPushThroughHttpServerAndDeactivatesOn410() {
        WebPushConfig config = createConfig();
        WebPushClientService clientService = createLocalClientService(config);
        PushSubscriptionRepository subRepo = mock(PushSubscriptionRepository.class);
        WebPushService webPushService = new WebPushService(config, clientService, subRepo, new ObjectMapper());

        String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/fcm/send/bld-sub";
        PushPreferences prefs = new PushPreferences();
        prefs.setAllowMessagePush(true);
        prefs.setAllowMessagePreview(true);

        PushSubscription sub = new PushSubscription();
        sub.setId(UUID.randomUUID());
        sub.setEndpoint(endpoint);
        sub.setP256dh(clientP256dh);
        sub.setAuth(clientAuth);
        sub.setActive(true);

        when(subRepo.getPreferencesByNickname("XEON")).thenReturn(prefs);
        when(subRepo.findActiveSubscriptionsByNickname("XEON")).thenReturn(List.of(sub));

        webPushService.sendPushAsync("XEON", "Stayberry", "Yeni mesaj var", "/messages?user=Stayberry", "msg_Stayberry");

        assertEquals("POST", capturedMethod.get());
        assertEquals("high", capturedHeaders.get().getFirst("Urgency"));
        assertEquals("86400", capturedHeaders.get().getFirst("TTL"));
        verify(subRepo, never()).deactivateSubscriptionById(any());

        serverStatus = 410;
        webPushService.sendPushAsync("XEON", "Stayberry", "Yeni mesaj var", "/messages?user=Stayberry", "msg_Stayberry");
        verify(subRepo).deactivateSubscriptionById(sub.getId());

        serverStatus = 503;
        assertThrows(PushTemporaryException.class, () ->
                clientService.sendPush(endpoint, clientP256dh, clientAuth, "{}", 86400));
        serverStatus = 410;
        assertThrows(PushSubscriptionExpiredException.class, () ->
                clientService.sendPush(endpoint, clientP256dh, clientAuth, "{}", 86400));
    }
}
