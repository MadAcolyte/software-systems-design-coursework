package com.dev.desktop.http;

import com.dev.desktop.Constants;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ApiHttpClientTest {
    private HttpServer server;
    private ApiHttpClient client;
    private URI backendUri;
    private String method;
    private String path;
    private String authorization;
    private String accept;
    private String contentType;
    private String body;
    private int status = 200;
    private String response = "{}";

    @BeforeEach
    void startServer() throws Exception {
        server = LoopbackServer.start(exchange -> {
            method = exchange.getRequestMethod();
            path = exchange.getRequestURI().getPath();
            authorization = exchange.getRequestHeaders().getFirst("Authorization");
            accept = exchange.getRequestHeaders().getFirst("Accept");
            contentType = exchange.getRequestHeaders().getFirst("Content-Type");
            body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            LoopbackServer.respond(exchange, status, response);
        });
        backendUri = LoopbackServer.uri(server).resolve("/api/");
        client = new ApiHttpClient(backendUri);
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void sendsAuthenticatedJsonWithEscapedValues() throws Exception {
        client.sendAuthenticated("probe", HttpMethod.PUT, Map.of("name", "Quote \" and newline\n"), "test-token");

        assertEquals("PUT", method);
        assertEquals("/api/probe", path);
        assertEquals("Bearer test-token", authorization);
        assertEquals("application/json", accept);
        assertEquals("application/json", contentType);
        JsonNode sent = new ObjectMapper().readTree(body);
        assertEquals("Quote \" and newline\n", sent.get("name").asText());
    }

    @Test
    void doesNotReuseTokenOnLaterUnauthenticatedRequests() throws Exception {
        client.sendAuthenticated("/auth/me", HttpMethod.GET, null, "test-token");
        client.send("/auth/login", HttpMethod.POST, Map.of("email", "user@example.com"));

        assertEquals("/auth/login", path);
        assertNull(authorization);
    }

    @Test
    void sendsBodylessRequestsWithoutJsonContentType() throws Exception {
        for (HttpMethod verb : new HttpMethod[] {HttpMethod.GET, HttpMethod.DELETE}) {
            client.send("probe", verb, null);

            assertEquals(verb.name(), method);
            assertEquals("", body);
            assertEquals("application/json", accept);
            assertNull(contentType);
        }
    }

    @Test
    void returnsStatusAndBodyForTheFeatureClientToInterpret() throws Exception {
        status = 401;
        response = "Not a JSON response";

        var result = client.send("probe", HttpMethod.GET, null);

        assertEquals(401, result.statusCode());
        assertEquals(response, result.body());
    }

    @Test
    void defaultConstructorUsesConfiguredBackendUrl() throws Exception {
        String previousUrl = System.getProperty(Constants.API_URL_PROPERTY);
        System.setProperty(Constants.API_URL_PROPERTY, backendUri.toString());
        try {
            new ApiHttpClient().send("probe", HttpMethod.GET, null);
            assertEquals("/api/probe", path);
        } finally {
            if (previousUrl == null) {
                System.clearProperty(Constants.API_URL_PROPERTY);
            } else {
                System.setProperty(Constants.API_URL_PROPERTY, previousUrl);
            }
        }
    }
}
