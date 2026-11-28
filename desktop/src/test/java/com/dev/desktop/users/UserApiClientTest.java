package com.dev.desktop.users;

import com.dev.desktop.api.ApiException;
import com.dev.desktop.api.LoopbackServer;
import com.dev.desktop.auth.AuthenticationException;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.auth.UserRole;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class UserApiClientTest {
    private HttpServer server;
    private UserApiClient api;
    private final LoginSession session = new LoginSession("a".repeat(43), Instant.now().plusSeconds(300));
    private int status = 200;
    private String response = "[]";
    private String authorization;
    private String method;
    private String path;
    private String body;

    @BeforeEach
    void start() throws Exception {
        server = LoopbackServer.start(exchange -> {
            authorization = exchange.getRequestHeaders().getFirst("Authorization");
            method = exchange.getRequestMethod();
            path = exchange.getRequestURI().getPath();
            body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            LoopbackServer.respond(exchange, status, response);
        });
        api = new UserApiClient(LoopbackServer.uri(server));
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
    void mapsHttpErrorsToSafeMessages() {
        status = 409;
        response = "{\"error\":\"User ID unavailable\"}";
        ApiException conflict = assertThrows(ApiException.class,
                () -> api.createUser(session, "A", "B", "a@b.c", "pw", UserRole.EMPLOYEE));
        assertFalse(conflict.getMessage().contains("User ID unavailable"));

        status = 403;
        assertThrows(ApiException.class, () -> api.users(session));

        status = 401;
        assertThrows(AuthenticationException.class, () -> api.users(session));
    }
}
