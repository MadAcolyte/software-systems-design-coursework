package com.dev.desktop.engineer;

import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.auth.SessionApiClient;
import com.dev.desktop.http.ApiErrorMessages;
import com.dev.desktop.http.ApiException;
import com.dev.desktop.http.ApiHttpClient;
import com.dev.desktop.http.HttpMethod;
import com.dev.desktop.user.UserRole;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.dev.desktop.http.JsonFields.requireArray;

/** Blocking engineer administration operations. Call outside the JavaFX application thread. */
public class EngineerApiClient {
    private static final String USERS_PATH = "/users";
    private static final String TEMPLATES_PATH = "/templates";
    private static final String AI_CONFIG_PATH = "/config/ai";
    private static final String GMAIL_STATUS_PATH = "/gmail/connection/status";
    private static final String GMAIL_AUTHORIZE_PATH = "/gmail/connection/authorize";
    private static final String GMAIL_CONNECTION_PATH = "/gmail/connection";

    private static final ApiErrorMessages ERRORS = new ApiErrorMessages(
            "Check the fields and try again.",
            ApiErrorMessages.ACCESS_DENIED,
            ApiErrorMessages.NOT_FOUND,
            "This change conflicts with the current data. Refresh and try again.");

    private final SessionApiClient api;
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public EngineerApiClient() {
        this(new ApiHttpClient());
    }

    public EngineerApiClient(URI backendUri) {
        this(new ApiHttpClient(backendUri));
    }

    private EngineerApiClient(ApiHttpClient http) {
        api = new SessionApiClient(http, ERRORS);
    }

    // ----- Users -----

    public List<ManagedUser> users(LoginSession session) throws IOException, InterruptedException {
        List<ManagedUser> users = new ArrayList<>();
        for (JsonNode node : requireArray(api.request(session, USERS_PATH, HttpMethod.GET, null))) {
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
        return mapper.treeToValue(api.request(session, USERS_PATH, HttpMethod.POST, body), ManagedUser.class);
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
        return mapper.treeToValue(api.request(session, USERS_PATH + "/" + id, HttpMethod.PUT, body), ManagedUser.class);
    }

    public void deleteUser(LoginSession session, long id) throws IOException, InterruptedException {
        api.request(session, USERS_PATH + "/" + id, HttpMethod.DELETE, null);
    }

    // ----- Phishing templates -----

    public List<PhishingTemplate> templates(LoginSession session) throws IOException, InterruptedException {
        List<PhishingTemplate> templates = new ArrayList<>();
        for (JsonNode node : requireArray(api.request(session, TEMPLATES_PATH, HttpMethod.GET, null))) {
            templates.add(mapper.treeToValue(node, PhishingTemplate.class));
        }
        return List.copyOf(templates);
    }

    public PhishingTemplate createTemplate(LoginSession session, PhishingTemplate template)
            throws IOException, InterruptedException {
        return mapper.treeToValue(api.request(session, TEMPLATES_PATH, HttpMethod.POST, templateBody(template)),
                PhishingTemplate.class);
    }

    public PhishingTemplate updateTemplate(LoginSession session, PhishingTemplate template)
            throws IOException, InterruptedException {
        return mapper.treeToValue(api.request(session, TEMPLATES_PATH + "/" + template.id(), HttpMethod.PUT,
                templateBody(template)), PhishingTemplate.class);
    }

    public void deleteTemplate(LoginSession session, long id) throws IOException, InterruptedException {
        api.request(session, TEMPLATES_PATH + "/" + id, HttpMethod.DELETE, null);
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
        return mapper.treeToValue(api.request(session, AI_CONFIG_PATH, HttpMethod.GET, null), AiConfig.class);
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
        return mapper.treeToValue(api.request(session, AI_CONFIG_PATH, HttpMethod.PUT, body), AiConfig.class);
    }

    // ----- Gmail connections -----

    public GmailStatus gmailStatus(LoginSession session) throws IOException, InterruptedException {
        JsonNode node = api.request(session, GMAIL_STATUS_PATH, HttpMethod.GET, null);
        return new GmailStatus(node.path("sender").asBoolean(false), node.path("reports").asBoolean(false));
    }

    public String gmailAuthorizationUrl(LoginSession session, GmailPurpose purpose)
            throws IOException, InterruptedException {
        JsonNode node = api.request(session, GMAIL_AUTHORIZE_PATH + purposeQuery(purpose), HttpMethod.POST, null);
        String url = node.path("authorizationUrl").asText(null);
        if (url == null || url.isBlank()) {
            throw new ApiException(ApiErrorMessages.INVALID_RESPONSE);
        }
        return url;
    }

    public void gmailDisconnect(LoginSession session, GmailPurpose purpose)
            throws IOException, InterruptedException {
        String path = GMAIL_CONNECTION_PATH + purposeQuery(purpose);
        api.request(session, path, HttpMethod.DELETE, null);
    }

    private static String purposeQuery(GmailPurpose purpose) {
        return "?purpose=" + purpose.name().toLowerCase(Locale.ROOT);
    }

    public enum GmailPurpose { SENDER, REPORTS }
}
