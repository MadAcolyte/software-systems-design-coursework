package com.dev.desktop.engineer;

import com.dev.desktop.Constants;
import com.dev.desktop.auth.AuthenticationException;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.http.LoopbackServer;
import com.dev.desktop.user.UserRole;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EngineerApiClientTest {
    private HttpServer server;
    private EngineerApiClient api;
    private final LoginSession session = new LoginSession("a".repeat(43), Instant.now().plusSeconds(300));
    private int status = 200;
    private String response = "[]";
    private String authorization;
    private String method;
    private String path;
    private String query;
    private String body;

    @BeforeEach
    void start() throws Exception {
        server = LoopbackServer.start(exchange -> {
            authorization = exchange.getRequestHeaders().getFirst(Constants.AUTHORIZATION_HEADER);
            method = exchange.getRequestMethod();
            path = exchange.getRequestURI().getPath();
            query = exchange.getRequestURI().getRawQuery();
            body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            LoopbackServer.respond(exchange, status, response);
        });
        api = new EngineerApiClient(LoopbackServer.uri(server));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void loadsUsersWithBearerCredentials() throws Exception {
        response = "[{\"id\":5,\"name\":\"Ada\",\"surname\":\"Byron\",\"email\":\"ada@example.com\","
                + "\"role\":\"CYBERSECURITY_ANALYST\",\"createdAt\":\"2026-01-01T00:00:00Z\"}]";
        List<ManagedUser> users = api.users(session);
        assertEquals("GET", method);
        assertEquals("/users", path);
        assertEquals("Bearer " + session.accessToken(), authorization);
        assertEquals(1, users.size());
        assertEquals("Ada Byron", users.getFirst().fullName());
        assertEquals(UserRole.CYBERSECURITY_ANALYST, users.getFirst().role());
    }

    @Test
    void createsUserSendingPlainPasswordAndRole() throws Exception {
        status = 201;
        response = "{\"id\":9,\"name\":\"Nik\",\"surname\":\"Tesla\",\"email\":\"nik@example.com\",\"role\":\"EMPLOYEE\"}";
        ManagedUser created = api.createUser(session, "Nik", "Tesla", "nik@example.com", "s3cret", UserRole.EMPLOYEE);
        assertEquals("POST", method);
        assertEquals("/users", path);
        assertTrue(body.contains("\"password\":\"s3cret\""));
        assertTrue(body.contains("\"role\":\"EMPLOYEE\""));
        assertFalse(body.contains("passwordHash"));
        assertFalse(body.contains("\"id\""), "ID is assigned by the server, not sent by the client");
        assertEquals(9, created.id());
    }

    @Test
    void updatesProfileWithoutRoleOrPasswordWhenNotProvided() throws Exception {
        response = "{\"id\":9,\"name\":\"Nik\",\"surname\":\"T\",\"email\":\"n@example.com\",\"role\":\"EMPLOYEE\"}";
        api.updateUser(session, 9, "Nik", "T", "n@example.com", null, null);
        assertEquals("PUT", method);
        assertEquals("/users/9", path);
        assertTrue(body.contains("\"email\":\"n@example.com\""));
        assertFalse(body.contains("role"));
        assertFalse(body.contains("password"));
    }

    @Test
    void updatesRoleAndResetsPasswordWhenProvided() throws Exception {
        response = "{\"id\":9,\"name\":\"Nik\",\"surname\":\"T\",\"email\":\"n@example.com\",\"role\":\"CYBERSECURITY_ANALYST\"}";
        api.updateUser(session, 9, "Nik", "T", "n@example.com", UserRole.CYBERSECURITY_ANALYST, "newpass");
        assertEquals("PUT", method);
        assertEquals("/users/9", path);
        assertTrue(body.contains("\"role\":\"CYBERSECURITY_ANALYST\""));
        assertTrue(body.contains("\"password\":\"newpass\""));
    }

    @Test
    void omitsBlankPasswordOnUpdate() throws Exception {
        response = "{\"id\":9,\"name\":\"Nik\",\"surname\":\"T\",\"email\":\"n@example.com\",\"role\":\"EMPLOYEE\"}";
        api.updateUser(session, 9, "Nik", "T", "n@example.com", UserRole.EMPLOYEE, "   ");
        assertFalse(body.contains("password"));
        assertTrue(body.contains("\"role\":\"EMPLOYEE\""));
    }

    @Test
    void deletesUser() throws Exception {
        response = "{}";
        api.deleteUser(session, 7);
        assertEquals("DELETE", method);
        assertEquals("/users/7", path);
    }

    @Test
    void createsTemplateWithDifficultyAndHtml() throws Exception {
        status = 200;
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

    @Test
    void readsAndSavesAiConfig() throws Exception {
        response = "{\"geminiModel\":\"gemini-3.5-flash-lite\",\"geminiBaseUrl\":\"https://g\","
                + "\"geminiApiKeyConfigured\":true,\"maxReplies\":3,\"maxGenerationAttempts\":2,\"pollIntervalMs\":30000}";
        AiConfig config = api.aiConfig(session);
        assertEquals("GET", method);
        assertEquals("/config/ai", path);
        assertTrue(config.geminiApiKeyConfigured());
        assertEquals(3, config.maxReplies());

        api.saveAiConfig(session, "gemini-x", "https://g", 4, 5, 60000);
        assertEquals("PUT", method);
        assertEquals("/config/ai", path);
        assertTrue(body.contains("\"geminiModel\":\"gemini-x\""));
        assertTrue(body.contains("\"pollIntervalMs\":60000"));
    }

    @Test
    void readsGmailStatusAndRequestsAuthorizationPerPurpose() throws Exception {
        response = "{\"sender\":true,\"reports\":false}";
        GmailStatus gmailStatus = api.gmailStatus(session);
        assertEquals("/gmail/connection/status", path);
        assertTrue(gmailStatus.sender());
        assertFalse(gmailStatus.reports());

        response = "{\"authorizationUrl\":\"https://accounts.google.com/o\"}";
        String url = api.gmailAuthorizationUrl(session, EngineerApiClient.GmailPurpose.REPORTS);
        assertEquals("POST", method);
        assertEquals("/gmail/connection/authorize", path);
        assertEquals("purpose=reports", query);
        assertEquals("https://accounts.google.com/o", url);

        response = "";
        api.gmailDisconnect(session, EngineerApiClient.GmailPurpose.SENDER);
        assertEquals("DELETE", method);
        assertEquals("/gmail/connection", path);
        assertEquals("purpose=sender", query);
    }

    @Test
    void mapsHttpErrorsToSafeMessages() {
        status = 409;
        response = "{\"error\":\"User ID unavailable\"}";
        EngineerApiClient.ApiException conflict = assertThrows(EngineerApiClient.ApiException.class,
                () -> api.createUser(session, "A", "B", "a@b.c", "pw", UserRole.EMPLOYEE));
        assertFalse(conflict.getMessage().contains("User ID unavailable"));

        status = 403;
        assertThrows(EngineerApiClient.ApiException.class, () -> api.users(session));

        status = 401;
        assertThrows(AuthenticationException.class, () -> api.users(session));
    }
}
