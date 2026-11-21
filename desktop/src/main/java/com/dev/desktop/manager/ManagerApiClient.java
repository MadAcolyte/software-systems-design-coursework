package com.dev.desktop.manager;

import com.dev.desktop.Constants;
import com.dev.desktop.auth.AuthenticationException;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.http.ApiHttpClient;
import com.dev.desktop.http.HttpMethod;
import com.dev.desktop.user.UserRole;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Blocking manager API operations. Call outside the JavaFX application thread. */
public class ManagerApiClient {
    private static final String CAMPAIGNS_PATH = "/campaigns";
    private static final String CAMPAIGN_SUMMARY_SUFFIX = "/summary";
    private static final String TEMPLATES_PATH = "/templates";
    private static final String DIRECTORY_PATH = "/users/directory";
    private static final int HTTP_FORBIDDEN = 403;
    private static final int HTTP_NOT_FOUND = 404;
    private static final int HTTP_CONFLICT = 409;
    private static final String JSON_TEMPLATE_ID = "templateId";
    private static final String JSON_ANALYST_ID = "analystId";
    private static final String JSON_TARGET_IDS = "targetIds";
    private static final String INVALID_CAMPAIGN_FIELDS = "Check the campaign name, template, analyst and employee selection.";
    private static final String MANAGER_ACCESS_DENIED = "You do not have permission to access this data.";
    private static final String CAMPAIGN_NOT_FOUND = "This item no longer exists. Refresh the list.";
    private static final String CAMPAIGN_STATUS_CHANGED = "The campaign status has changed. Refresh before trying again.";
    private static final String MANAGER_REQUEST_FAILED = "The server could not complete the operation. Please try again.";

    private final ApiHttpClient httpClient;
    private final ManagerResponseDecoder decoder = new ManagerResponseDecoder();

    public ManagerApiClient() {
        httpClient = new ApiHttpClient();
    }

    public ManagerApiClient(URI backendUri) {
        httpClient = new ApiHttpClient(backendUri);
    }

    public List<Campaign> campaigns(LoginSession session) throws IOException, InterruptedException {
        List<Campaign> campaigns = new ArrayList<>();
        for (JsonNode node : decoder.requireArray(request(session, CAMPAIGNS_PATH, HttpMethod.GET, null))) {
            campaigns.add(decoder.readCampaign(node));
        }
        return List.copyOf(campaigns);
    }

    public CampaignSummary summary(LoginSession session, long id) throws IOException, InterruptedException {
        String path = CAMPAIGNS_PATH + "/" + id + CAMPAIGN_SUMMARY_SUFFIX;
        return decoder.readSummary(request(session, path, HttpMethod.GET, null));
    }

    public List<TemplateOption> templates(LoginSession session) throws IOException, InterruptedException {
        List<TemplateOption> templates = new ArrayList<>();
        for (JsonNode node : decoder.requireArray(request(session, TEMPLATES_PATH, HttpMethod.GET, null))) {
            templates.add(decoder.readTemplate(node));
        }
        return List.copyOf(templates);
    }

    public List<Person> people(LoginSession session) throws IOException, InterruptedException {
        List<Person> people = new ArrayList<>();
        for (JsonNode node : decoder.requireArray(request(session, DIRECTORY_PATH, HttpMethod.GET, null))) {
            people.add(decoder.readPerson(node));
        }
        return List.copyOf(people);
    }

    public Campaign save(LoginSession session, Long campaignId, String name, TemplateOption template,
                         Person analyst, List<Person> targets) throws IOException, InterruptedException {
        Map<String, Object> configuration = Map.of(
                Constants.JSON_NAME, name,
                JSON_TEMPLATE_ID, template.id(),
                JSON_ANALYST_ID, analyst.id(),
                JSON_TARGET_IDS, targets.stream().map(Person::id).toList());
        String path = CAMPAIGNS_PATH + (campaignId == null ? "" : "/" + campaignId);
        HttpMethod method = campaignId == null ? HttpMethod.POST : HttpMethod.PUT;
        return decoder.readCampaign(request(session, path, method, configuration));
    }

    public void delete(LoginSession session, long id) throws IOException, InterruptedException {
        request(session, CAMPAIGNS_PATH + "/" + id, HttpMethod.DELETE, null);
    }

    private JsonNode request(LoginSession session, String path, HttpMethod method, Object body)
            throws IOException, InterruptedException {
        if (!session.expiresAt().isAfter(Instant.now())) {
            throw new AuthenticationException(Constants.SESSION_EXPIRED);
        }
        HttpResponse<String> response = httpClient.sendAuthenticated(path, method, body, session.accessToken());
        return switch (response.statusCode()) {
            case Constants.HTTP_OK -> decoder.readJson(response.body());
            case Constants.HTTP_UNAUTHORIZED -> throw new AuthenticationException(Constants.SESSION_EXPIRED);
            case Constants.HTTP_BAD_REQUEST -> throw new ApiException(INVALID_CAMPAIGN_FIELDS);
            case HTTP_FORBIDDEN -> throw new ApiException(MANAGER_ACCESS_DENIED);
            case HTTP_NOT_FOUND -> throw new ApiException(CAMPAIGN_NOT_FOUND);
            case HTTP_CONFLICT -> throw new ApiException(CAMPAIGN_STATUS_CHANGED);
            default -> throw new ApiException(MANAGER_REQUEST_FAILED);
        };
    }

    public enum Status { DRAFT, ACTIVE, PAUSED, COMPLETED }

    public record TemplateOption(long id, String name) {
        @Override
        public String toString() {
            return name;
        }
    }

    public record Person(long id, String name, String surname, String email, UserRole role) {
        @Override
        public String toString() {
            return (name + " " + surname).trim() + " <" + email + ">";
        }
    }

    public record Campaign(long id, String name, Status status, TemplateOption template, Person analyst,
                           List<Person> targets, Instant createdAt, Instant completedAt) {
        public Campaign {
            targets = List.copyOf(targets);
        }

        public boolean editable() {
            return status == Status.DRAFT;
        }

        public boolean deletable() {
            return status == Status.DRAFT;
        }

        // The lifecycle checks mirror backend Campaign rules, so the analyst never sends a request that must fail.
        public boolean startable() {
            return status == Status.DRAFT;
        }

        public boolean pausable() {
            return status == Status.ACTIVE;
        }

        public boolean resumable() {
            return status == Status.PAUSED;
        }

        public boolean completable() {
            return status == Status.ACTIVE || status == Status.PAUSED;
        }

        /** Emails can be queued only while the campaign is active. */
        public boolean acceptsEmails() {
            return status == Status.ACTIVE;
        }
    }

    /** Only these messages, never raw backend bodies, may be shown in the UI. */
    public static class ApiException extends IOException {
        public ApiException(String message) {
            super(message);
        }
    }
}
