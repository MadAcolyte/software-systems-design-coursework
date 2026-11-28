package com.dev.desktop.campaign.results;

import com.dev.desktop.api.ApiException;
import com.dev.desktop.api.LoopbackServer;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.campaign.CampaignSummary;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static com.dev.desktop.campaign.CampaignFixtures.CAMPAIGN;
import static com.dev.desktop.campaign.CampaignFixtures.SUMMARY;
import static org.junit.jupiter.api.Assertions.*;

class CampaignResultsApiClientTest {
    private HttpServer server;
    private CampaignResultsApiClient api;
    private final LoginSession session = new LoginSession("a".repeat(43), Instant.now().plusSeconds(300));
    private String response = "[]";
    private String authorization;
    private String method;
    private String path;

    @BeforeEach
    void start() throws Exception {
        server = LoopbackServer.start(exchange -> {
            authorization = exchange.getRequestHeaders().getFirst("Authorization");
            method = exchange.getRequestMethod();
            path = exchange.getRequestURI().getPath();
            LoopbackServer.respond(exchange, 200, response);
        });
        api = new CampaignResultsApiClient(LoopbackServer.uri(server));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void listsTheCampaignsTheUserMaySee() throws Exception {
        response = "[" + CAMPAIGN + "]";

        assertEquals(7, api.campaigns(session).getFirst().id());
        assertEquals("GET", method);
        assertEquals("/campaigns", path);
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
}
