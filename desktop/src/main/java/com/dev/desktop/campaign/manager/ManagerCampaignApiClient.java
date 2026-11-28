package com.dev.desktop.campaign.manager;

import com.dev.desktop.api.ApiErrorMessages;
import com.dev.desktop.api.ApiHttpClient;
import com.dev.desktop.api.HttpMethod;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.auth.SessionApiClient;
import com.dev.desktop.campaign.Campaign;
import com.dev.desktop.campaign.CampaignResponseDecoder;
import com.dev.desktop.campaign.Person;
import com.dev.desktop.campaign.TemplateOption;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.dev.desktop.api.JsonFields.requireArray;

/** Campaign configuration by the manager. Blocking; call outside the JavaFX application thread. */
public class ManagerCampaignApiClient {
    private static final String CAMPAIGNS_PATH = "/campaigns";
    private static final String TEMPLATES_PATH = "/templates";
    private static final String DIRECTORY_PATH = "/users/directory";
    private static final String JSON_NAME = "name";
    private static final String JSON_TEMPLATE_ID = "templateId";
    private static final String JSON_ANALYST_ID = "analystId";
    private static final String JSON_TARGET_IDS = "targetIds";

    private static final ApiErrorMessages ERRORS = new ApiErrorMessages(
            "Check the campaign name, template, analyst and employee selection.",
            "You do not have permission to access this data.",
            ApiErrorMessages.NOT_FOUND,
            "The campaign status has changed. Refresh before trying again.");

    private final SessionApiClient api;
    private final CampaignResponseDecoder decoder = new CampaignResponseDecoder();

    public ManagerCampaignApiClient() {
        this(new ApiHttpClient());
    }

    public ManagerCampaignApiClient(URI backendUri) {
        this(new ApiHttpClient(backendUri));
    }

    private ManagerCampaignApiClient(ApiHttpClient http) {
        api = new SessionApiClient(http, ERRORS);
    }

    public List<Campaign> campaigns(LoginSession session) throws IOException, InterruptedException {
        return decoder.readCampaigns(api.request(session, CAMPAIGNS_PATH, HttpMethod.GET, null));
    }

    public List<TemplateOption> templates(LoginSession session) throws IOException, InterruptedException {
        List<TemplateOption> templates = new ArrayList<>();
        for (JsonNode node : requireArray(api.request(session, TEMPLATES_PATH, HttpMethod.GET, null))) {
            templates.add(decoder.readTemplate(node));
        }
        return List.copyOf(templates);
    }

    /** Analysts and employees of the manager's organization. */
    public List<Person> people(LoginSession session) throws IOException, InterruptedException {
        List<Person> people = new ArrayList<>();
        for (JsonNode node : requireArray(api.request(session, DIRECTORY_PATH, HttpMethod.GET, null))) {
            people.add(decoder.readPerson(node));
        }
        return List.copyOf(people);
    }

    /** Creates the campaign when {@code campaignId} is null, otherwise replaces the draft's configuration. */
    public Campaign save(LoginSession session, Long campaignId, String name, TemplateOption template,
                         Person analyst, List<Person> targets) throws IOException, InterruptedException {
        Map<String, Object> configuration = Map.of(
                JSON_NAME, name,
                JSON_TEMPLATE_ID, template.id(),
                JSON_ANALYST_ID, analyst.id(),
                JSON_TARGET_IDS, targets.stream().map(Person::id).toList());
        String path = CAMPAIGNS_PATH + (campaignId == null ? "" : "/" + campaignId);
        HttpMethod method = campaignId == null ? HttpMethod.POST : HttpMethod.PUT;
        return decoder.readCampaign(api.request(session, path, method, configuration));
    }

    public void delete(LoginSession session, long id) throws IOException, InterruptedException {
        api.request(session, CAMPAIGNS_PATH + "/" + id, HttpMethod.DELETE, null);
    }
}
