package com.dev.desktop.configuration;

import com.dev.desktop.api.LoopbackServer;
import com.dev.desktop.auth.LoginSession;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class ConfigurationApiClientTest {
    private HttpServer server;
    private ConfigurationApiClient api;
    private final LoginSession session = new LoginSession("a".repeat(43), Instant.now().plusSeconds(300));
    private String response = "{}";
    private String method;
    private String path;
    private String query;
    private String body;

    @BeforeEach
    void start() throws Exception {
        server = LoopbackServer.start(exchange -> {
            method = exchange.getRequestMethod();
            path = exchange.getRequestURI().getPath();
            query = exchange.getRequestURI().getRawQuery();
            body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            LoopbackServer.respond(exchange, 200, response);
        });
        api = new ConfigurationApiClient(LoopbackServer.uri(server));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void readsAndSavesAiConfig() throws Exception {
        response = "{\"geminiModel\":\"gemini-3.5-flash-lite\",\"geminiBaseUrl\":\"https://g\","
                + "\"geminiApiKeyConfigured\":true,\"maxReplies\":3,\"maxGenerationAttempts\":2,\"pollIntervalMs\":30000}";
        AiConfig config = api.aiConfig(session);
        assertEquals("GET", method);
        assertEquals("/config/ai", path);
        assertTrue(config.geminiApiKeyConfigured());
        assertEquals(3, config.maxReplies());

        api.saveAiConfig(session, "gemini-x", 4, 5);
        assertEquals("PUT", method);
        assertEquals("/config/ai", path);
        assertTrue(body.contains("\"geminiModel\":\"gemini-x\""));
        assertTrue(body.contains("\"maxReplies\":4"));
        assertTrue(body.contains("\"maxGenerationAttempts\":5"));
        assertFalse(body.contains("geminiBaseUrl"));
        assertFalse(body.contains("pollIntervalMs"));
    }

    @Test
    void readsGmailStatusAndRequestsAuthorizationPerPurpose() throws Exception {
        response = "{\"sender\":true,\"reports\":false}";
        GmailStatus gmailStatus = api.gmailStatus(session);
        assertEquals("/gmail/connection/status", path);
        assertTrue(gmailStatus.sender());
        assertFalse(gmailStatus.reports());

        response = "{\"authorizationUrl\":\"https://accounts.google.com/o\"}";
        String url = api.gmailAuthorizationUrl(session, GmailPurpose.REPORTS);
        assertEquals("POST", method);
        assertEquals("/gmail/connection/authorize", path);
        assertEquals("purpose=reports", query);
        assertEquals("https://accounts.google.com/o", url);

        response = "";
        api.gmailDisconnect(session, GmailPurpose.SENDER);
        assertEquals("DELETE", method);
        assertEquals("/gmail/connection", path);
        assertEquals("purpose=sender", query);
    }
}
