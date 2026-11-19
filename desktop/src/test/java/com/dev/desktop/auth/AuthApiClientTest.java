package com.dev.desktop.auth;

import com.dev.desktop.user.UserRole;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.dev.desktop.http.LoopbackServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class AuthApiClientTest {
    private HttpServer server;
    private AuthApiClient client;
    private String authorization;
    private String method;
    private int status;
    private String response;
    private final AtomicReference<String> requestBody = new AtomicReference<>();

    @BeforeEach
    void startServer() throws Exception {
        server = LoopbackServer.start(exchange -> {
            String path = exchange.getRequestURI().getPath();
            method = exchange.getRequestMethod();
            if (path.equals("/auth/login") && method.equals("POST")) {
                requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            } else if (path.equals("/auth/me") && method.equals("GET")) {
                authorization = exchange.getRequestHeaders().getFirst("Authorization");
            } else {
                LoopbackServer.respond(exchange, 404, "{}");
                return;
            }
            LoopbackServer.respond(exchange, status, response);
        });
        client = new AuthApiClient(LoopbackServer.uri(server));
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void sendsEscapedCredentialsAndAcceptsBackendSession() throws Exception {
        status = 200;
        Instant expiry = Instant.now().plusSeconds(3600);
        String token = "a".repeat(43);
        response = "{\"accessToken\":\"" + token + "\",\"tokenType\":\"Bearer\",\"expiresAt\":\"" + expiry + "\"}";
        LoginSession session = client.login("user@example.com", "quote\"slash\\newline\n");
        var sent = new ObjectMapper().readTree(requestBody.get());
        assertEquals("quote\"slash\\newline\n", sent.get("password").asText());
        assertEquals("user@example.com", sent.get("email").asText());
        assertEquals(token, session.accessToken());
        assertEquals(expiry, session.expiresAt());
        assertFalse(session.toString().contains(token));
    }

    @Test
    void rejectsWrongCredentialsWithoutExposingServerBody() {
        status = 401;
        response = "private server details";
        var error = assertThrows(AuthenticationException.class, () -> client.login("user@example.com", "wrong"));
        assertEquals("Invalid email or password.", error.getMessage());
    }

    @Test
    void rejectsMalformedAndExpiredSessions() {
        status = 200;
        for (String body : new String[] {"null", "not json", "{}",
                "{\"accessToken\":\"" + "a".repeat(43) + "\",\"tokenType\":\"Bearer\",\"expiresAt\":\"2000-01-01T00:00:00Z\"}"}) {
            response = body;
            assertThrows(AuthenticationException.class, () -> client.login("user@example.com", "secret"));
        }
    }

    @Test
    void reportsServerFailureWithoutExposingResponse() {
        status = 500;
        response = "database password or stack trace";
        var error = assertThrows(AuthenticationException.class, () -> client.login("user@example.com", "secret"));
        assertEquals("The server could not complete login. Please try again.", error.getMessage());
    }
    @Test
    void loadsProfileUsingBearerToken() throws Exception {
        status = 200;
        response = """
                {"id":1,"name":"Jan","surname":"Kowalski","email":"manager@example.com",
                 "role":"CYBERSECURITY_MANAGER","organization":{"id":1}}
                """;
        AuthenticatedUser profile = client.me(new LoginSession("a".repeat(43), Instant.now().plusSeconds(60)));
        assertEquals("GET", method);
        assertEquals("Bearer " + "a".repeat(43), authorization);
        assertEquals(1, profile.id());
        assertEquals(1L, profile.organizationId());
        assertEquals("manager@example.com", profile.email());
        assertEquals(UserRole.CYBERSECURITY_MANAGER, profile.role());
    }

    @Test
    void rejectsInvalidProfilesAndUnknownRoles() {
        status = 200;
        for (String body : new String[] {"null", "not json", "{}",
                "{\"id\":1.5,\"email\":\"x@example.com\",\"role\":\"EMPLOYEE\"}",
                "{\"id\":9223372036854775808,\"email\":\"x@example.com\",\"role\":\"EMPLOYEE\"}",
                "{\"email\":\"x@example.com\",\"role\":\"EMPLOYEE\"}",
                "{\"id\":1,\"email\":\"x@example.com\",\"role\":\"ADMIN\"}"}) {
            response = body;
            assertThrows(AuthenticationException.class,
                    () -> client.me(new LoginSession("a".repeat(43), Instant.now().plusSeconds(60))));
        }
    }

    @Test
    void reportsExpiredProfileSessionWithoutServerDetails() {
        status = 401;
        response = "private server details";
        var error = assertThrows(AuthenticationException.class,
                () -> client.me(new LoginSession("a".repeat(43), Instant.now().plusSeconds(60))));
        assertEquals("Your session has expired. Please sign in again.", error.getMessage());
    }

    @Test
    void reportsInvalidLoginFieldsWithoutExposingServerBody() {
        status = 400;
        response = "private server details";
        var error = assertThrows(AuthenticationException.class,
                () -> client.login("invalid-email", "secret"));
        assertEquals("Check the email and password fields.", error.getMessage());
    }

    @Test
    void reportsProfileServerFailureWithoutExposingResponse() {
        status = 500;
        response = "database password or stack trace";
        var error = assertThrows(AuthenticationException.class,
                () -> client.me(new LoginSession("a".repeat(43), Instant.now().plusSeconds(60))));
        assertEquals("Could not load your profile. Please try again.", error.getMessage());
    }
}
