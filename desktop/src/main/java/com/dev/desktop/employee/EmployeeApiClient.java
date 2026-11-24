package com.dev.desktop.employee;

import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.auth.SessionApiClient;
import com.dev.desktop.http.ApiErrorMessages;
import com.dev.desktop.http.ApiException;
import com.dev.desktop.http.ApiHttpClient;
import com.dev.desktop.http.HttpMethod;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.dev.desktop.http.JsonFields.instantOrNull;
import static com.dev.desktop.http.JsonFields.requireArray;
import static com.dev.desktop.http.JsonFields.textOrNull;

/** Blocking operations of the signed-in employee. Call outside the JavaFX application thread. */
public class EmployeeApiClient {
    private static final String ASSIGNMENTS_PATH = "/api/employee/training-assignments";
    private static final String RESULTS_PATH = "/api/employee/results";
    private static final String RATING_PATH_TEMPLATE = "/api/employee/trainings/%d/rating";

    private static final ApiErrorMessages ERRORS = new ApiErrorMessages(
            "Check the rating and try again.",
            ApiErrorMessages.ACCESS_DENIED,
            ApiErrorMessages.NOT_FOUND,
            "This action is not available now. Refresh and try again.");

    private final SessionApiClient api;

    public EmployeeApiClient() {
        this(new ApiHttpClient());
    }

    public EmployeeApiClient(URI backendUri) {
        this(new ApiHttpClient(backendUri));
    }

    private EmployeeApiClient(ApiHttpClient http) {
        api = new SessionApiClient(http, ERRORS);
    }

    public List<TrainingAssignmentView> assignments(LoginSession session) throws IOException, InterruptedException {
        List<TrainingAssignmentView> assignments = new ArrayList<>();
        for (JsonNode node : requireArray(api.request(session, ASSIGNMENTS_PATH, HttpMethod.GET, null))) {
            assignments.add(readAssignment(node));
        }
        return List.copyOf(assignments);
    }

    /** The employee's own simulation results; the backend lists only those whose outcome is settled. */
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

    public TrainingAssignmentView acknowledge(LoginSession session, long assignmentId)
            throws IOException, InterruptedException {
        String path = ASSIGNMENTS_PATH + "/" + assignmentId + "/acknowledge";
        return readAssignment(api.request(session, path, HttpMethod.POST, null));
    }

    /** Returns the employee's rating for the training, or null when they have not rated it yet. */
    public TrainingRatingView rating(LoginSession session, long trainingId) throws IOException, InterruptedException {
        JsonNode node = api.getOrNull(session, ratingPath(trainingId));
        return node == null ? null : readRating(node);
    }

    public TrainingRatingView createRating(LoginSession session, long trainingId, int score, String comment)
            throws IOException, InterruptedException {
        return readRating(api.request(session, ratingPath(trainingId), HttpMethod.POST, ratingBody(score, comment)));
    }

    public TrainingRatingView updateRating(LoginSession session, long trainingId, int score, String comment)
            throws IOException, InterruptedException {
        return readRating(api.request(session, ratingPath(trainingId), HttpMethod.PUT, ratingBody(score, comment)));
    }

    public void deleteRating(LoginSession session, long trainingId) throws IOException, InterruptedException {
        api.request(session, ratingPath(trainingId), HttpMethod.DELETE, null);
    }

    private static String ratingPath(long trainingId) {
        return String.format(RATING_PATH_TEMPLATE, trainingId);
    }

    private static Map<String, Object> ratingBody(int score, String comment) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("score", score);
        body.put("comment", comment);
        return body;
    }

    private static TrainingAssignmentView readAssignment(JsonNode node) throws ApiException {
        JsonNode training = node.path("training");
        return new TrainingAssignmentView(
                node.path("id").asLong(),
                node.path("status").asText(""),
                instantOrNull(node, "assignedAt"),
                instantOrNull(node, "materialAcknowledgedAt"),
                instantOrNull(node, "completedAt"),
                training.path("id").asLong(),
                training.path("title").asText(""),
                textOrNull(training, "description"),
                textOrNull(training, "learningContent"),
                textOrNull(training, "materialUrl"));
    }

    private static TrainingRatingView readRating(JsonNode node) {
        return new TrainingRatingView(
                node.path("id").asLong(),
                node.path("trainingId").asLong(),
                node.path("score").asInt(),
                textOrNull(node, "comment"));
    }

    /** A training assigned to the employee; completed means the material was acknowledged. */
    public record TrainingAssignmentView(long id, String status, Instant assignedAt, Instant acknowledgedAt,
                                         Instant completedAt, long trainingId, String title, String description,
                                         String learningContent, String materialUrl) {
        public boolean completed() {
            return "COMPLETED".equals(status);
        }

        public boolean hasMaterialUrl() {
            return materialUrl != null && !materialUrl.isBlank();
        }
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

    /** The employee's own review of a training they completed. */
    public record TrainingRatingView(long id, long trainingId, int score, String comment) {}
}
