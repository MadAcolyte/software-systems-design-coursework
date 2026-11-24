package com.dev.desktop.manager;

import com.dev.desktop.Constants;
import com.dev.desktop.auth.AuthenticationException;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.http.LoopbackServer;
import com.dev.desktop.http.ApiException;
import com.dev.desktop.manager.ManagerApiClient.*;
import com.dev.desktop.user.UserRole;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.dev.desktop.manager.ManagerFixtures.CAMPAIGN;
import static com.dev.desktop.manager.ManagerFixtures.SUMMARY;
import static org.junit.jupiter.api.Assertions.*;

class ManagerApiClientTest {
    private HttpServer server;
    private ManagerApiClient api;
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
            authorization = exchange.getRequestHeaders().getFirst(Constants.AUTHORIZATION_HEADER);
            method = exchange.getRequestMethod();
            path = exchange.getRequestURI().getPath();
            body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            LoopbackServer.respond(exchange, status, response);
        });
        api = new ManagerApiClient(LoopbackServer.uri(server));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void loadsCampaignsWithBearerCredentials() throws Exception {
        response = "[" + CAMPAIGN + "]";
        Campaign campaign = api.campaigns(session).getFirst();
        assertEquals("Bearer " + session.accessToken(), authorization);
        assertEquals("GET", method);
        assertEquals("/campaigns", path);
        assertTrue(campaign.editable());
        assertTrue(campaign.deletable());
        assertEquals(1, campaign.targets().size());
    }

    @Test
    void loadsSummaryCountsAndParticipantsFromTheSummaryEndpoint() throws Exception {
        response = SUMMARY;

        CampaignSummary summary = api.summary(session, 7);

        assertEquals("GET", method);
        assertEquals("/campaigns/7/summary", path);
        assertEquals("Bearer " + session.accessToken(), authorization);
        assertEquals(2, summary.targeted());
        assertEquals(1, summary.count(CampaignSummary.Outcome.FAILED));
        assertEquals(0, summary.count(CampaignSummary.Outcome.SUCCESSFUL_DETECTION));
        assertEquals(1, summary.count(CampaignSummary.DeliveryStatus.SENT));
        assertEquals(2, summary.participants().size());
        assertEquals("Jan Test <jan@example.com>", summary.participants().getFirst().employee());
        assertEquals(Instant.parse("2026-11-18T10:00:00Z"), summary.participants().getFirst().sentAt());
        assertNull(summary.participants().get(1).sentAt());
    }

    @Test
    void rejectsSummaryWithMissingCountsOrUnknownValues() {
        for (String invalid : new String[]{"{}", "[]",
                SUMMARY.replace("\"FAILED\":1,", ""),
                SUMMARY.replace("\"targeted\":2", "\"targeted\":-1"),
                SUMMARY.replace("\"state\":\"COMPLETED\"", "\"state\":\"LOST\""),
                SUMMARY.replace("2026-11-18T10:00:00Z", "invalid")}) {
            response = invalid;
            assertThrows(ApiException.class, () -> api.summary(session, 7));
        }
    }

    private Campaign loadCampaign(String campaignJson) throws Exception {
        response = "[" + campaignJson + "]";
        return api.campaigns(session).getFirst();
    }

    @Test
    void sendsOnlyConfigurationWhenCreatingAndUpdating() throws Exception {
        Campaign campaign = loadCampaign(CAMPAIGN);
        response = CAMPAIGN;
        api.save(session, null, "Quote \" and newline\n", campaign.template(), campaign.analyst(), campaign.targets());
        assertEquals("POST", method);
        assertEquals("/campaigns", path);
        var json = new ObjectMapper().readTree(body);
        assertEquals(4, json.size());
        assertEquals("Quote \" and newline\n", json.get("name").asText());
        assertEquals(2, json.get("templateId").asLong());
        assertEquals(3, json.get("analystId").asLong());
        assertEquals(4, json.get("targetIds").get(0).asLong());

        api.save(session, 7L, "Updated", campaign.template(), campaign.analyst(), List.of());
        assertEquals("PUT", method);
        assertEquals("/campaigns/7", path);
        assertTrue(new ObjectMapper().readTree(body).get("targetIds").isEmpty());

        api.delete(session, 7);
        assertEquals("DELETE", method);
        assertEquals("/campaigns/7", path);
        assertEquals("", body);
    }

    @Test
    void loadsScopedDirectory() throws Exception {
        response = """
                [{"id":1,"name":"A","surname":"B","email":"a@example.com","role":"CYBERSECURITY_ANALYST"}]
                """;
        assertEquals(List.of(1L), api.people(session).stream().map(Person::id).toList());
        assertEquals(UserRole.CYBERSECURITY_ANALYST, api.people(session).getFirst().role());
        assertEquals("/users/directory", path);
    }

    @Test
    void rejectsUnknownRoleAsInvalidData() {
        response = """
                [{"id":1,"name":"A","surname":"B","email":"a@example.com","role":"ADMINISTRATOR"}]
                """;
        assertThrows(ApiException.class, () -> api.people(session));
    }

    @Test
    void exposesSafeMessagesForAuthorizationConflictAndServerFailures() {
        response = "private server details";
        Map<Integer, String> messages = Map.of(
                400, "Check the campaign name, template, analyst and employee selection.",
                403, "You do not have permission to access this data.",
                404, "This item no longer exists. Refresh the list.",
                409, "The campaign status has changed. Refresh before trying again.",
                500, "The server could not complete the operation. Please try again.");
        for (var entry : messages.entrySet()) {
            status = entry.getKey();
            var failure = assertThrows(ApiException.class, () -> api.campaigns(session));
            assertEquals(entry.getValue(), failure.getMessage());
            assertFalse(failure.getMessage().contains(response));
        }
        status = 401;
        assertEquals(Constants.SESSION_EXPIRED,
                assertThrows(AuthenticationException.class, () -> api.campaigns(session)).getMessage());
    }

    @Test
    void refusesExpiredSessionBeforeSendingRequest() {
        LoginSession expired = new LoginSession("a".repeat(43), Instant.EPOCH);
        assertThrows(AuthenticationException.class, () -> api.campaigns(expired));
        assertNull(method);
    }

    @Test
    void rejectsMalformedManagerData() {
        for (String invalid : new String[] {"null", "not json", "{}", "[{}]",
                "[" + CAMPAIGN.replace("DRAFT", "UNKNOWN") + "]",
                "[" + CAMPAIGN.replace("2026-11-18T09:00:00Z", "invalid") + "]"}) {
            response = invalid;
            assertThrows(ApiException.class, () -> api.campaigns(session));
        }
    }

    @Test
    void acceptsMissingTimestamps() throws Exception {
        var json = (com.fasterxml.jackson.databind.node.ObjectNode) new ObjectMapper().readTree(CAMPAIGN);
        json.remove("createdAt");
        json.remove("completedAt");
        Campaign campaign = loadCampaign(json.toString());
        assertNull(campaign.createdAt());
        assertNull(campaign.completedAt());
    }

    @Test
    void respectsLifecycleRulesForEditingAndDeleting() throws Exception {
        for (Status state : Status.values()) {
            Campaign campaign = loadCampaign(CAMPAIGN.replace("DRAFT", state.name()));
            assertEquals(state == Status.DRAFT, campaign.editable());
            assertEquals(state == Status.DRAFT, campaign.deletable());
        }
    }

    @Test
    void formatsDatesInVilniusOnBothSidesOfTheSpringClockChange() {
        assertEquals("-", ManagerDates.format(null));
        assertEquals("2026-03-29 02:59", ManagerDates.format(Instant.parse("2026-03-29T00:59:00Z")));
        assertEquals("2026-03-29 04:00", ManagerDates.format(Instant.parse("2026-03-29T01:00:00Z")));
    }

    @Test
    void validatesDirectoryResponse() {
        response = "{}";
        assertThrows(ApiException.class, () -> api.people(session));
        assertEquals("/users/directory", path);
        status = 401;
        assertThrows(AuthenticationException.class, () -> api.people(session));
    }

    @Test
    void campaignKeepsAnImmutableSnapshotOfTargets() throws Exception {
        Campaign parsed = loadCampaign(CAMPAIGN);
        List<Person> targets = new ArrayList<>(parsed.targets());
        Campaign copy = new Campaign(parsed.id(), parsed.name(), parsed.status(), parsed.template(),
                parsed.analyst(), targets, parsed.createdAt(), parsed.completedAt());

        targets.clear();

        assertEquals(parsed.targets(), copy.targets());
        assertThrows(UnsupportedOperationException.class, () -> parsed.targets().clear());
        assertThrows(UnsupportedOperationException.class, () -> copy.targets().clear());
    }

}
