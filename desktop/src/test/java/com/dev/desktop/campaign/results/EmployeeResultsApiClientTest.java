package com.dev.desktop.campaign.results;

import com.dev.desktop.api.LoopbackServer;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.campaign.results.EmployeeResultsApiClient.SimulationResultView;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class EmployeeResultsApiClientTest {
    private HttpServer server;
    private EmployeeResultsApiClient api;
    private final LoginSession session = new LoginSession("a".repeat(43), Instant.now().plusSeconds(300));
    private volatile String response = "";
    private volatile String path;

    @BeforeEach
    void start() throws Exception {
        server = LoopbackServer.start(exchange -> {
            path = exchange.getRequestURI().getPath();
            LoopbackServer.respond(exchange, 200, response);
        });
        api = new EmployeeResultsApiClient(LoopbackServer.uri(server));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void loadsOwnSimulationResults() throws Exception {
        response = """
                [{"campaignId":7,"campaignName":"Seminar","sentAt":"2026-11-11T10:00:00Z",
                  "outcome":"SUCCESSFUL_DETECTION","decidedAt":"2026-11-11T10:05:00Z"},
                 {"campaignId":8,"campaignName":"Invoice","sentAt":"2026-11-12T10:00:00Z",
                  "outcome":"UNDETERMINED","decidedAt":null}]
                """;

        List<SimulationResultView> results = api.results(session);

        assertEquals("/api/employee/results", path);
        assertEquals(2, results.size());
        assertEquals("Seminar", results.get(0).campaignName());
        assertEquals("Reported - success", results.get(0).outcomeLabel());
        assertEquals(Instant.parse("2026-11-11T10:05:00Z"), results.get(0).decidedAt());
        assertEquals("No response", results.get(1).outcomeLabel());
        assertNull(results.get(1).decidedAt());
    }
}
