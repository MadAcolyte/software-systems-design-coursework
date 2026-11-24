package com.dev.desktop.analyst;

import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.auth.SessionApiClient;
import com.dev.desktop.http.ApiErrorMessages;
import com.dev.desktop.http.ApiException;
import com.dev.desktop.http.ApiHttpClient;
import com.dev.desktop.http.HttpMethod;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.dev.desktop.http.JsonFields.instantOrNull;
import static com.dev.desktop.http.JsonFields.requireArray;
import static com.dev.desktop.http.JsonFields.textOrNull;

/** Blocking training operations of the analyst. Call outside the JavaFX application thread. */
public class AnalystTrainingApiClient {
    private static final String TRAININGS_PATH = "/api/analyst/trainings";
    private static final String EMPLOYEES_PATH = "/api/analyst/employees";

    private static final ApiErrorMessages ERRORS = new ApiErrorMessages(
            "Check the training details and employee selection, then try again.",
            ApiErrorMessages.ACCESS_DENIED,
            "This training no longer exists. Refresh the list.",
            "Some employees are already assigned, or the training was archived. Refresh.");

    private final SessionApiClient api;

    public AnalystTrainingApiClient() {
        this(new ApiHttpClient());
    }

    public AnalystTrainingApiClient(URI backendUri) {
        this(new ApiHttpClient(backendUri));
    }

    private AnalystTrainingApiClient(ApiHttpClient http) {
        api = new SessionApiClient(http, ERRORS);
    }

    public List<TrainingView> trainings(LoginSession session, String query) throws IOException, InterruptedException {
        String path = TRAININGS_PATH;
        if (query != null && !query.isBlank()) {
            path += "?q=" + URLEncoder.encode(query.strip(), StandardCharsets.UTF_8);
        }
        List<TrainingView> trainings = new ArrayList<>();
        for (JsonNode node : requireArray(api.request(session, path, HttpMethod.GET, null))) {
            trainings.add(readTraining(node));
        }
        return List.copyOf(trainings);
    }

    public List<EmployeeOption> employees(LoginSession session) throws IOException, InterruptedException {
        List<EmployeeOption> employees = new ArrayList<>();
        for (JsonNode node : requireArray(api.request(session, EMPLOYEES_PATH, HttpMethod.GET, null))) {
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
        return readTraining(api.request(session, TRAININGS_PATH, HttpMethod.POST, body));
    }

    /** Assigns the training to each employee; the server rejects the whole request if any is already assigned. */
    public void assignEmployees(LoginSession session, long trainingId, List<Long> employeeIds)
            throws IOException, InterruptedException {
        String path = TRAININGS_PATH + "/" + trainingId + "/assignments";
        api.request(session, path, HttpMethod.POST, Map.of("employeeIds", employeeIds));
    }

    private static TrainingView readTraining(JsonNode node) throws ApiException {
        return new TrainingView(node.path("id").asLong(), node.path("title").asText(""),
                textOrNull(node, "description"), textOrNull(node, "learningContent"),
                textOrNull(node, "materialUrl"), instantOrNull(node, "createdAt"), node.path("active").asBoolean(true));
    }

    private static EmployeeOption readEmployee(JsonNode node) {
        return new EmployeeOption(node.path("id").asLong(), node.path("name").asText(""),
                node.path("surname").asText(""), node.path("email").asText(""));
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
