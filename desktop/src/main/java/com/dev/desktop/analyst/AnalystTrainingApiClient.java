package com.dev.desktop.analyst;

import com.dev.desktop.Constants;
import com.dev.desktop.auth.AuthenticationException;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.http.ApiHttpClient;
import com.dev.desktop.http.HttpMethod;
import com.dev.desktop.manager.ManagerApiClient.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Blocking training operations of the analyst. Call outside the JavaFX application thread. */
public class AnalystTrainingApiClient {
    private static final String TRAININGS_PATH = "/api/analyst/trainings";
    private static final String EMPLOYEES_PATH = "/api/analyst/employees";

    private static final int HTTP_CREATED = 201;
    private static final int HTTP_FORBIDDEN = 403;
    private static final int HTTP_NOT_FOUND = 404;
    private static final int HTTP_CONFLICT = 409;

    private static final String INVALID_FIELDS = "Check the training details and employee selection, then try again.";
    private static final String ACCESS_DENIED = "You do not have permission to perform this operation.";
    private static final String NOT_FOUND = "This training no longer exists. Refresh the list.";
    private static final String CONFLICT = "Some employees are already assigned, or the training was archived. Refresh.";
    private static final String REQUEST_FAILED = "The server could not complete the operation. Please try again.";
    private static final String INVALID_RESPONSE = "The server returned invalid data.";

    private final ApiHttpClient httpClient;
    private final ObjectMapper mapper = new ObjectMapper();

    public AnalystTrainingApiClient() {
        httpClient = new ApiHttpClient();
    }

    public AnalystTrainingApiClient(URI backendUri) {
        httpClient = new ApiHttpClient(backendUri);
    }

    public List<TrainingView> trainings(LoginSession session, String query) throws IOException, InterruptedException {
        String path = TRAININGS_PATH;
        if (query != null && !query.isBlank()) {
            path += "?q=" + URLEncoder.encode(query.strip(), StandardCharsets.UTF_8);
        }
        List<TrainingView> trainings = new ArrayList<>();
        for (JsonNode node : requireArray(request(session, path, HttpMethod.GET, null))) {
            trainings.add(readTraining(node));
        }
        return List.copyOf(trainings);
    }

    public List<EmployeeOption> employees(LoginSession session) throws IOException, InterruptedException {
        List<EmployeeOption> employees = new ArrayList<>();
        for (JsonNode node : requireArray(request(session, EMPLOYEES_PATH, HttpMethod.GET, null))) {
            employees.add(readEmployee(node));
        }
        return List.copyOf(employees);
    }

    public TrainingView createTraining(LoginSession session, String title, String description,
                                       String learningContent, String materialUrl)
            throws IOException, InterruptedException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", title);
        body.put("description", description);
        body.put("learningContent", learningContent);
        body.put("materialUrl", materialUrl);
        return readTraining(request(session, TRAININGS_PATH, HttpMethod.POST, body));
    }

    /** Assigns the training to each employee; the server rejects the whole request if any is already assigned. */
    public void assignEmployees(LoginSession session, long trainingId, List<Long> employeeIds)
            throws IOException, InterruptedException {
        String path = TRAININGS_PATH + "/" + trainingId + "/assignments";
        request(session, path, HttpMethod.POST, Map.of("employeeIds", employeeIds));
    }

    private JsonNode request(LoginSession session, String path, HttpMethod method, Object body)
            throws IOException, InterruptedException {
        if (!session.expiresAt().isAfter(Instant.now())) {
            throw new AuthenticationException(Constants.SESSION_EXPIRED);
        }
        HttpResponse<String> response = httpClient.sendAuthenticated(path, method, body, session.accessToken());
        return switch (response.statusCode()) {
            case Constants.HTTP_OK, HTTP_CREATED -> readJson(response.body());
            case Constants.HTTP_UNAUTHORIZED -> throw new AuthenticationException(Constants.SESSION_EXPIRED);
            case Constants.HTTP_BAD_REQUEST -> throw new ApiException(INVALID_FIELDS);
            case HTTP_FORBIDDEN -> throw new ApiException(ACCESS_DENIED);
            case HTTP_NOT_FOUND -> throw new ApiException(NOT_FOUND);
            case HTTP_CONFLICT -> throw new ApiException(CONFLICT);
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

    private TrainingView readTraining(JsonNode node) throws ApiException {
        JsonNode createdAt = node.path("createdAt");
        Instant created;
        try {
            created = createdAt.isNull() || createdAt.isMissingNode() ? null : Instant.parse(createdAt.asText());
        } catch (DateTimeParseException exception) {
            throw new ApiException(INVALID_RESPONSE);
        }
        return new TrainingView(node.path("id").asLong(), node.path("title").asText(""),
                textOrNull(node, "description"), textOrNull(node, "learningContent"),
                textOrNull(node, "materialUrl"), created, node.path("active").asBoolean(true));
    }

    private EmployeeOption readEmployee(JsonNode node) {
        return new EmployeeOption(node.path("id").asLong(), node.path("name").asText(""),
                node.path("surname").asText(""), node.path("email").asText(""));
    }

    private static String textOrNull(JsonNode parent, String field) {
        JsonNode value = parent.path(field);
        return value.isNull() || value.isMissingNode() ? null : value.asText();
    }

    public record TrainingView(long id, String title, String description, String learningContent,
                               String materialUrl, Instant createdAt, boolean active) {
        @Override
        public String toString() {
            return title;
        }
    }

    public record EmployeeOption(long id, String name, String surname, String email) {
        @Override
        public String toString() {
            return (name + " " + surname).trim() + " <" + email + ">";
        }
    }
}
