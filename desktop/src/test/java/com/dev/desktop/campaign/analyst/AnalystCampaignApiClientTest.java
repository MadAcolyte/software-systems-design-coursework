package com.dev.desktop.campaign.analyst;

import com.dev.desktop.api.ApiErrorMessages;
import com.dev.desktop.api.ApiException;
import com.dev.desktop.api.LoopbackServer;
import com.dev.desktop.auth.AuthenticationException;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.campaign.Campaign;
import com.dev.desktop.campaign.CampaignSummary.DeliveryStatus;
import com.dev.desktop.campaign.analyst.AnalystCampaignApiClient.Delivery;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AnalystCampaignApiClientTest {
    static final String ACTIVE_CAMPAIGN = """
            {"id":7,"name":"Awareness","status":"ACTIVE",
             "template":{"id":2,"name":"Invoice"},
             "analyst":{"id":3,"name":"Anna","surname":"Nowak","email":"anna@example.com","role":"CYBERSECURITY_ANALYST"},
             "targets":[{"id":4,"name":"Jan","surname":"Test","email":"jan@example.com","role":"EMPLOYEE"}],
             "createdAt":"2026-11-18T09:00:00Z","completedAt":null}
            """;

    private HttpServer server;
    private AnalystCampaignApiClient api;
    private final LoginSession session = new LoginSession("a".repeat(43), Instant.now().plusSeconds(300));
    private volatile int status = 200;
    private volatile String response = "";
    private volatile String authorization;
    private volatile String method;
    private volatile String path;
    private volatile String body;

    @BeforeEach
    void start() throws Exception {
        server = LoopbackServer.start(exchange -> {
            authorization = exchange.getRequestHeaders().getFirst("Authorization");
            method = exchange.getRequestMethod();
            path = exchange.getRequestURI().getPath();
            body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            LoopbackServer.respond(exchange, status, response);
        });
        api = new AnalystCampaignApiClient(LoopbackServer.uri(server));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void loadsAssignedCampaignsWithBearerCredentials() throws Exception {
        response = "[" + ACTIVE_CAMPAIGN + "]";

        Campaign campaign = api.assignedCampaigns(session).getFirst();

        assertEquals("GET", method);
        assertEquals("/campaigns", path);
        assertEquals("Bearer " + session.accessToken(), authorization);
        assertEquals("Awareness", campaign.name());
    }

    @Test
    void lifecycleRulesFollowCampaignStatus() throws Exception {
        response = "[" + ACTIVE_CAMPAIGN + "]";
        Campaign active = api.assignedCampaigns(session).getFirst();
        response = "[" + ACTIVE_CAMPAIGN.replace("\"ACTIVE\"", "\"PAUSED\"") + "]";
        Campaign paused = api.assignedCampaigns(session).getFirst();

        assertFalse(active.startable());
        assertTrue(active.pausable());
        assertTrue(active.completable());
        assertTrue(active.acceptsEmails());
        assertTrue(paused.resumable());
        assertTrue(paused.completable());
        assertFalse(paused.acceptsEmails());
    }

    @Test
    void lifecycleOperationsPostToTheirEndpointsWithoutBody() throws Exception {
        api.start(session, 7);
        assertEquals("POST /campaigns/7/start", method + " " + path);
        api.pause(session, 7);
        assertEquals("POST /campaigns/7/pause", method + " " + path);
        api.resume(session, 7);
        assertEquals("POST /campaigns/7/resume", method + " " + path);
        api.complete(session, 7);
        assertEquals("POST /campaigns/7/complete", method + " " + path);
        assertEquals("", body);
    }

    @Test
    void sendEmailsPostsOnlyTheSenderAndAcceptsQueuedResponse() throws Exception {
        status = 202;

        api.sendEmails(session, 7, "security@example.com");

        assertEquals("POST /campaigns/7/send", method + " " + path);
        assertEquals("{\"sender\":\"security@example.com\"}", body);
    }

    @Test
    void readsDeliveriesWithOptionalSentTime() throws Exception {
        response = """
                [{"recipient":"jan@example.com","status":"SENT","sentAt":"2026-11-18T10:00:00Z"},
                 {"recipient":"eva@example.com","status":"PENDING","sentAt":null}]
                """;

        List<Delivery> deliveries = api.deliveries(session, 7);

        assertEquals("GET /campaigns/7/deliveries", method + " " + path);
        assertEquals(new Delivery("jan@example.com", DeliveryStatus.SENT, Instant.parse("2026-11-18T10:00:00Z")),
                deliveries.getFirst());
        assertNull(deliveries.get(1).sentAt());
    }

    @Test
    void rejectsMalformedDeliveries() {
        for (String invalid : List.of("{}", "[{\"status\":\"SENT\"}]",
                "[{\"recipient\":\"jan@example.com\",\"status\":\"LOST\"}]")) {
            response = invalid;
            assertThrows(ApiException.class, () -> api.deliveries(session, 7));
        }
    }

    @Test
    void exposesSafeMessagesInsteadOfServerBodies() {
        response = "private server details";
        for (int failure : List.of(400, 403, 404, 409, 500)) {
            status = failure;
            var exception = assertThrows(ApiException.class, () -> api.start(session, 7));
            assertFalse(exception.getMessage().contains("private"));
        }
        status = 401;
        assertEquals(ApiErrorMessages.SESSION_EXPIRED,
                assertThrows(AuthenticationException.class, () -> api.start(session, 7)).getMessage());
    }

    @Test
    void refusesExpiredSessionBeforeSendingRequest() {
        LoginSession expired = new LoginSession("a".repeat(43), Instant.now().minusSeconds(1));

        assertThrows(AuthenticationException.class, () -> api.start(expired, 7));
        assertNull(method);
    }
}
