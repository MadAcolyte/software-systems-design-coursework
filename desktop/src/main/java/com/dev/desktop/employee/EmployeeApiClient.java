package com.dev.desktop.employee;

import com.dev.desktop.Constants;
import com.dev.desktop.auth.AuthenticationException;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.http.ApiHttpClient;
import com.dev.desktop.http.HttpMethod;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Blocking operations of the signed-in employee. Call outside the JavaFX application thread. */
public class EmployeeApiClient {
    private static final String ASSIGNMENTS_PATH = "/api/employee/training-assignments";
    private static final String RESULTS_PATH = "/api/employee/results";
    private static final String RATING_PATH_TEMPLATE = "/api/employee/trainings/%d/rating";

    private static final int HTTP_CREATED = 201;
    private static final int HTTP_NO_CONTENT = 204;
    private static final int HTTP_FORBIDDEN = 403;
    private static final int HTTP_NOT_FOUND = 404;
    private static final int HTTP_CONFLICT = 409;

    private static final String INVALID_FIELDS = "Check the rating and try again.";
    private static final String ACCESS_DENIED = "You do not have permission to perform this operation.";
    private static final String NOT_FOUND = "This item no longer exists. Refresh the list.";
    private static final String ACTION_CONFLICT = "This action is not available now. Refresh and try again.";
    private static final String REQUEST_FAILED = "The server could not complete the operation. Please try again.";
    private static final String INVALID_RESPONSE = "The server returned invalid data.";

    private final ApiHttpClient httpClient;
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public EmployeeApiClient() {
        httpClient = new ApiHttpClient();
    }

    public EmployeeApiClient(URI backendUri) {
        httpClient = new ApiHttpClient(backendUri);
    }

    public List<TrainingAssignmentView> assignments(LoginSession session) throws IOException, InterruptedException {
        List<TrainingAssignmentView> assignments = new ArrayList<>();
        for (JsonNode node : requireArray(request(session, ASSIGNMENTS_PATH, HttpMethod.GET, null))) {
            assignments.add(readAssignment(node));
        }
        return List.copyOf(assignments);
    }

    /** The employee's own simulation results; the backend lists only those whose outcome is settled. */
    public List<SimulationResultView> results(LoginSession session) throws IOException, InterruptedException {
        List<SimulationResultView> results = new ArrayList<>();
        for (JsonNode node : requireArray(request(session, RESULTS_PATH, HttpMethod.GET, null))) {
            results.add(new SimulationResultView(
                    node.path("campaignName").asText(""),
                    instant(node, "sentAt"),
                    node.path("outcome").asText(""),
                    instant(node, "decidedAt")));
        }
        return List.copyOf(results);
    }

    public TrainingAssignmentView acknowledge(LoginSession session, long assignmentId)
            throws IOException, InterruptedException {
        String path = ASSIGNMENTS_PATH + "/" + assignmentId + "/acknowledge";
        return readAssignment(request(session, path, HttpMethod.POST, null));
    }

    /** Returns the employee's rating for the training, or null when they have not rated it yet. */
    public TrainingRatingView rating(LoginSession session, long trainingId) throws IOException, InterruptedException {
        JsonNode node = requestAllowingNotFound(session, ratingPath(trainingId));
        return node == null ? null : readRating(node);
    }

    public TrainingRatingView createRating(LoginSession session, long trainingId, int score, String comment)
            throws IOException, InterruptedException {
        return readRating(request(session, ratingPath(trainingId), HttpMethod.POST, ratingBody(score, comment)));
    }

    public TrainingRatingView updateRating(LoginSession session, long trainingId, int score, String comment)
            throws IOException, InterruptedException {
        return readRating(request(session, ratingPath(trainingId), HttpMethod.PUT, ratingBody(score, comment)));
    }

    public void deleteRating(LoginSession session, long trainingId) throws IOException, InterruptedException {
        request(session, ratingPath(trainingId), HttpMethod.DELETE, null);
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

    private JsonNode request(LoginSession session, String path, HttpMethod method, Object body)
            throws IOException, InterruptedException {
        return decode(send(session, path, method, body));
    }

    /** Like {@link #request} but returns null for 404 instead of failing, so callers can detect absence. */
    private JsonNode requestAllowingNotFound(LoginSession session, String path)
            throws IOException, InterruptedException {
        HttpResponse<String> response = send(session, path, HttpMethod.GET, null);
        if (response.statusCode() == HTTP_NOT_FOUND) {
            return null;
        }
        return decode(response);
    }

    private HttpResponse<String> send(LoginSession session, String path, HttpMethod method, Object body)
            throws IOException, InterruptedException {
        if (!session.expiresAt().isAfter(Instant.now())) {
            throw new AuthenticationException(Constants.SESSION_EXPIRED);
        }
        return httpClient.sendAuthenticated(path, method, body, session.accessToken());
    }

    private JsonNode decode(HttpResponse<String> response) throws IOException {
        return switch (response.statusCode()) {
            case Constants.HTTP_OK, HTTP_CREATED, HTTP_NO_CONTENT -> readJson(response.body());
            case Constants.HTTP_UNAUTHORIZED -> throw new AuthenticationException(Constants.SESSION_EXPIRED);
            case Constants.HTTP_BAD_REQUEST -> throw new ApiException(INVALID_FIELDS);
            case HTTP_FORBIDDEN -> throw new ApiException(ACCESS_DENIED);
            case HTTP_NOT_FOUND -> throw new ApiException(NOT_FOUND);
            case HTTP_CONFLICT -> throw new ApiException(ACTION_CONFLICT);
            default -> throw new ApiException(REQUEST_FAILED);
        };
    }

    private JsonNode readJson(String body) throws IOException {
        if (body == null || body.isBlank()) {
            return mapper.createObjectNode();
        }
        try {
            return mapper.readTree(body);
        } catch (IOException exception) {
            throw new ApiException(REQUEST_FAILED);
        }
    }

    private JsonNode requireArray(JsonNode node) throws ApiException {
        if (node == null || !node.isArray()) {
            throw new ApiException(REQUEST_FAILED);
        }
        return node;
    }

    private TrainingAssignmentView readAssignment(JsonNode node) throws ApiException {
        JsonNode training = node.path("training");
        return new TrainingAssignmentView(
                node.path("id").asLong(),
                node.path("status").asText(""),
                instant(node, "assignedAt"),
                instant(node, "materialAcknowledgedAt"),
                instant(node, "completedAt"),
                training.path("id").asLong(),
                training.path("title").asText(""),
                textOrNull(training, "description"),
                textOrNull(training, "learningContent"),
                textOrNull(training, "materialUrl"));
    }

    private TrainingRatingView readRating(JsonNode node) throws ApiException {
        return new TrainingRatingView(
                node.path("id").asLong(),
                node.path("trainingId").asLong(),
                node.path("score").asInt(),
                textOrNull(node, "comment"));
    }

    private static String textOrNull(JsonNode parent, String field) {
        JsonNode value = parent.path(field);
        return value.isNull() || value.isMissingNode() ? null : value.asText();
    }

    private Instant instant(JsonNode parent, String field) throws ApiException {
        JsonNode value = parent.path(field);
        if (value.isNull() || value.isMissingNode()) {
            return null;
        }
        try {
            return Instant.parse(value.asText());
        } catch (DateTimeParseException exception) {
            throw new ApiException(INVALID_RESPONSE);
        }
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

    /** Only these messages, never raw backend bodies, may be shown in the UI. */
    public static class ApiException extends IOException {
        public ApiException(String message) {
            super(message);
        }
    }
}
