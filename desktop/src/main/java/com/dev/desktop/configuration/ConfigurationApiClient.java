package com.dev.desktop.configuration;

import com.dev.desktop.api.ApiErrorMessages;
import com.dev.desktop.api.ApiException;
import com.dev.desktop.api.ApiHttpClient;
import com.dev.desktop.api.HttpMethod;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.auth.SessionApiClient;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Gmail connections and Gemini AI settings, managed by the engineer. Blocking; call outside the JavaFX thread. */
public class ConfigurationApiClient {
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

    public ConfigurationApiClient() {
        this(new ApiHttpClient());
    }

    public ConfigurationApiClient(URI backendUri) {
        this(new ApiHttpClient(backendUri));
    }

    private ConfigurationApiClient(ApiHttpClient http) {
        api = new SessionApiClient(http, ERRORS);
    }

    // ----- AI configuration -----

    public AiConfig aiConfig(LoginSession session) throws IOException, InterruptedException {
        return mapper.treeToValue(api.request(session, AI_CONFIG_PATH, HttpMethod.GET, null), AiConfig.class);
    }

    /** Saves the settings of the signed-in engineer's organization; base URL and poll interval are server-only. */
    public AiConfig saveAiConfig(LoginSession session, String geminiModel, int maxReplies, int maxGenerationAttempts)
            throws IOException, InterruptedException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("geminiModel", geminiModel);
        body.put("maxReplies", maxReplies);
        body.put("maxGenerationAttempts", maxGenerationAttempts);
        return mapper.treeToValue(api.request(session, AI_CONFIG_PATH, HttpMethod.PUT, body), AiConfig.class);
    }

    // ----- Gmail connections -----

    public GmailStatus gmailStatus(LoginSession session) throws IOException, InterruptedException {
        JsonNode node = api.request(session, GMAIL_STATUS_PATH, HttpMethod.GET, null);
        return new GmailStatus(node.path("sender").asBoolean(false), node.path("reports").asBoolean(false));
    }

    /** Returns the Google sign-in URL; the browser completes the connection on the backend's callback. */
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
}
