package com.dev.desktop.templates;

import com.dev.desktop.api.ApiErrorMessages;
import com.dev.desktop.api.ApiHttpClient;
import com.dev.desktop.api.HttpMethod;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.auth.SessionApiClient;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.dev.desktop.api.JsonFields.requireArray;

/** Phishing template administration by the engineer. Blocking; call outside the JavaFX application thread. */
public class TemplateApiClient {
    private static final String TEMPLATES_PATH = "/templates";

    private static final ApiErrorMessages ERRORS = new ApiErrorMessages(
            "Check the fields and try again.",
            ApiErrorMessages.ACCESS_DENIED,
            ApiErrorMessages.NOT_FOUND,
            "This change conflicts with the current data. Refresh and try again.");

    private final SessionApiClient api;
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public TemplateApiClient() {
        this(new ApiHttpClient());
    }

    public TemplateApiClient(URI backendUri) {
        this(new ApiHttpClient(backendUri));
    }

    private TemplateApiClient(ApiHttpClient http) {
        api = new SessionApiClient(http, ERRORS);
    }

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

    /** The id is left out: the server assigns it on create and takes it from the path on update. */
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
}
