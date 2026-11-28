package com.dev.desktop.templates;

import com.dev.desktop.api.LoopbackServer;
import com.dev.desktop.auth.LoginSession;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class TemplateApiClientTest {
    private HttpServer server;
    private TemplateApiClient api;
    private final LoginSession session = new LoginSession("a".repeat(43), Instant.now().plusSeconds(300));
    private String response = "[]";
    private String method;
    private String path;
    private String body;

    @BeforeEach
    void start() throws Exception {
        server = LoopbackServer.start(exchange -> {
            method = exchange.getRequestMethod();
            path = exchange.getRequestURI().getPath();
            body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            LoopbackServer.respond(exchange, 200, response);
        });
        api = new TemplateApiClient(LoopbackServer.uri(server));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void createsTemplateWithDifficultyAndHtml() throws Exception {
        response = "{\"id\":3,\"name\":\"Invoice\",\"description\":\"d\",\"subject\":\"Pay\","
                + "\"bodyHtml\":\"<p>hi</p>\",\"landingPageUrl\":\"https://x\",\"difficulty\":\"HARD\"}";
        PhishingTemplate template = new PhishingTemplate(3, "Invoice", "d", "Pay", "<p>hi</p>", "https://x", Difficulty.HARD);
        PhishingTemplate saved = api.createTemplate(session, template);
        assertEquals("POST", method);
        assertEquals("/templates", path);
        assertTrue(body.contains("\"difficulty\":\"HARD\""));
        assertTrue(body.contains("\"bodyHtml\":\"<p>hi</p>\""));
        assertFalse(body.contains("\"id\""), "ID is assigned by the server, not sent by the client");
        assertEquals(Difficulty.HARD, saved.difficulty());
    }
}
