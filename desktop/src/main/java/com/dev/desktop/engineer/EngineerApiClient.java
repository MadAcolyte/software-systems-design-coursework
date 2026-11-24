package com.dev.desktop.engineer;

import com.dev.desktop.Constants;
import com.dev.desktop.auth.AuthenticationException;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.http.ApiHttpClient;
import com.dev.desktop.http.HttpMethod;
import com.dev.desktop.user.UserRole;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Blocking engineer administration operations. Call outside the JavaFX application thread. */
public class EngineerApiClient {
    private static final String USERS_PATH = "/users";
    private static final String TEMPLATES_PATH = "/templates";
    private static final String AI_CONFIG_PATH = "/config/ai";
    private static final String GMAIL_STATUS_PATH = "/gmail/connection/status";
    private static final String GMAIL_AUTHORIZE_PATH = "/gmail/connection/authorize";
    private static final String GMAIL_CONNECTION_PATH = "/gmail/connection";

    private static final int HTTP_CREATED = 201;
    private static final int HTTP_FORBIDDEN = 403;
    private static final int HTTP_NOT_FOUND = 404;
    private static final int HTTP_CONFLICT = 409;

    private static final String INVALID_FIELDS = "Check the fields and try again.";
    private static final String ACCESS_DENIED = "You do not have permission to perform this operation.";
    private static final String NOT_FOUND = "This item no longer exists. Refresh the list.";
    private static final String ID_CONFLICT = "That ID is already in use. Choose a different ID.";
    private static final String REQUEST_FAILED = "The server could not complete the operation. Please try again.";

    private final ApiHttpClient httpClient;
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public EngineerApiClient() {
        httpClient = new ApiHttpClient();
    }

    public EngineerApiClient(URI backendUri) {
        httpClient = new ApiHttpClient(backendUri);
    }

    // ----- Users -----

    public List<ManagedUser> users(LoginSession session) throws IOException, InterruptedException {
        List<ManagedUser> users = new ArrayList<>();
        for (JsonNode node : requireArray(request(session, USERS_PATH, HttpMethod.GET, null))) {
            users.add(mapper.treeToValue(node, ManagedUser.class));
        }
        return List.copyOf(users);
    }

    public ManagedUser createUser(LoginSession session, String name, String surname, String email,
                                  String password, UserRole role) throws IOException, InterruptedException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("surname", surname);
        body.put("email", email);
        body.put("password", password);
        body.put("role", role.name());
        return mapper.treeToValue(request(session, USERS_PATH, HttpMethod.POST, body), ManagedUser.class);
    }

    /** {@code role} may be null to keep the current role; {@code password} blank/null to keep the current one. */
    public ManagedUser updateUser(LoginSession session, long id, String name, String surname, String email,
                                  UserRole role, String password) throws IOException, InterruptedException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("surname", surname);
        body.put("email", email);
        if (role != null) {
            body.put("role", role.name());
        }
        if (password != null && !password.isBlank()) {
            body.put("password", password);
        }
        return mapper.treeToValue(request(session, USERS_PATH + "/" + id, HttpMethod.PUT, body), ManagedUser.class);
    }

    public void deleteUser(LoginSession session, long id) throws IOException, InterruptedException {
        request(session, USERS_PATH + "/" + id, HttpMethod.DELETE, null);
    }

    // ----- Phishing templates -----

    public List<PhishingTemplate> templates(LoginSession session) throws IOException, InterruptedException {
        List<PhishingTemplate> templates = new ArrayList<>();
        for (JsonNode node : requireArray(request(session, TEMPLATES_PATH, HttpMethod.GET, null))) {
            templates.add(mapper.treeToValue(node, PhishingTemplate.class));
        }
        return List.copyOf(templates);
    }

    public PhishingTemplate createTemplate(LoginSession session, PhishingTemplate template)
            throws IOException, InterruptedException {
        return mapper.treeToValue(request(session, TEMPLATES_PATH, HttpMethod.POST, templateBody(template)),
                PhishingTemplate.class);
    }

    public PhishingTemplate updateTemplate(LoginSession session, PhishingTemplate template)
            throws IOException, InterruptedException {
        return mapper.treeToValue(request(session, TEMPLATES_PATH + "/" + template.id(), HttpMethod.PUT,
                templateBody(template)), PhishingTemplate.class);
    }

    public void deleteTemplate(LoginSession session, long id) throws IOException, InterruptedException {
        request(session, TEMPLATES_PATH + "/" + id, HttpMethod.DELETE, null);
    }

    private static Map<String, Object> templateBody(PhishingTemplate template) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", template.name());
        body.put("description", template.description());
        body.put("subject", template.subject());
        body.put("bodyHtml", template.bodyHtml());
        body.put("landingPageUrl", template.landingPageUrl());
        body.put("difficulty", template.difficulty() == null ? null : template.difficulty().name());
        return body;
    }

    // ----- AI configuration -----

    public AiConfig aiConfig(LoginSession session) throws IOException, InterruptedException {
        return mapper.treeToValue(request(session, AI_CONFIG_PATH, HttpMethod.GET, null), AiConfig.class);
    }

    public AiConfig saveAiConfig(LoginSession session, String geminiModel, String geminiBaseUrl,
                                 int maxReplies, int maxGenerationAttempts, long pollIntervalMs)
            throws IOException, InterruptedException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("geminiModel", geminiModel);
        body.put("geminiBaseUrl", geminiBaseUrl);
        body.put("maxReplies", maxReplies);
        body.put("maxGenerationAttempts", maxGenerationAttempts);
        body.put("pollIntervalMs", pollIntervalMs);
        return mapper.treeToValue(request(session, AI_CONFIG_PATH, HttpMethod.PUT, body), AiConfig.class);
    }

    // ----- Gmail connections -----

    public GmailStatus gmailStatus(LoginSession session) throws IOException, InterruptedException {
        JsonNode node = request(session, GMAIL_STATUS_PATH, HttpMethod.GET, null);
        return new GmailStatus(node.path("sender").asBoolean(false), node.path("reports").asBoolean(false));
    }

    public String gmailAuthorizationUrl(LoginSession session, GmailPurpose purpose)
            throws IOException, InterruptedException {
        String path = GMAIL_AUTHORIZE_PATH + "?purpose=" + purpose.name().toLowerCase(java.util.Locale.ROOT);
        JsonNode node = request(session, path, HttpMethod.POST, null);
        String url = node.path("authorizationUrl").asText(null);
        if (url == null || url.isBlank()) {
            throw new ApiException(REQUEST_FAILED);
        }
        return url;
    }

    public void gmailDisconnect(LoginSession session, GmailPurpose purpose)
            throws IOException, InterruptedException {
        String path = GMAIL_CONNECTION_PATH + "?purpose=" + purpose.name().toLowerCase(java.util.Locale.ROOT);
        request(session, path, HttpMethod.DELETE, null);
    }

    // ----- Transport -----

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
            case HTTP_CONFLICT -> throw new ApiException(ID_CONFLICT);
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

    public enum GmailPurpose { SENDER, REPORTS }

    /** Only these messages, never raw backend bodies, may be shown in the UI. */
    public static class ApiException extends IOException {
        public ApiException(String message) {
            super(message);
        }
    }
}
