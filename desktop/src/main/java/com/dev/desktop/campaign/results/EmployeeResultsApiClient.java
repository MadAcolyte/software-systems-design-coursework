package com.dev.desktop.campaign.results;

import com.dev.desktop.api.ApiErrorMessages;
import com.dev.desktop.api.ApiHttpClient;
import com.dev.desktop.api.HttpMethod;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.auth.SessionApiClient;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static com.dev.desktop.api.JsonFields.instantOrNull;
import static com.dev.desktop.api.JsonFields.requireArray;

/** The signed-in employee's own simulation results. Blocking; call outside the JavaFX application thread. */
public class EmployeeResultsApiClient {
    private static final String RESULTS_PATH = "/api/employee/results";

    private static final ApiErrorMessages ERRORS = new ApiErrorMessages(
            ApiErrorMessages.REQUEST_FAILED,
            ApiErrorMessages.ACCESS_DENIED,
            ApiErrorMessages.NOT_FOUND,
            ApiErrorMessages.REQUEST_FAILED);

    private final SessionApiClient api;

    public EmployeeResultsApiClient() {
        this(new ApiHttpClient());
    }

    public EmployeeResultsApiClient(URI backendUri) {
        this(new ApiHttpClient(backendUri));
    }

    private EmployeeResultsApiClient(ApiHttpClient http) {
        api = new SessionApiClient(http, ERRORS);
    }

    /** The backend lists only the simulations whose outcome is settled. */
    public List<SimulationResultView> results(LoginSession session) throws IOException, InterruptedException {
        List<SimulationResultView> results = new ArrayList<>();
        for (JsonNode node : requireArray(api.request(session, RESULTS_PATH, HttpMethod.GET, null))) {
            results.add(new SimulationResultView(
                    node.path("campaignName").asText(""),
                    instantOrNull(node, "sentAt"),
                    node.path("outcome").asText(""),
                    instantOrNull(node, "decidedAt")));
        }
        return List.copyOf(results);
    }

    /** One simulation the employee took part in; outcome is the backend's CampaignOutcome name. */
    public record SimulationResultView(String campaignName, Instant sentAt, String outcome, Instant decidedAt) {
        public String outcomeLabel() {
            return switch (outcome) {
                case "SUCCESSFUL_DETECTION" -> "Reported - success";
                case "FAILED" -> "Clicked the link - failed";
                default -> "No response";
            };
        }
    }
}
