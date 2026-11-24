package com.dev.desktop.analyst;

import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.auth.SessionApiClient;
import com.dev.desktop.http.ApiErrorMessages;
import com.dev.desktop.http.ApiException;
import com.dev.desktop.http.ApiHttpClient;
import com.dev.desktop.http.HttpMethod;
import com.dev.desktop.manager.CampaignSummary.DeliveryStatus;
import com.dev.desktop.manager.ManagerApiClient.Campaign;
import com.dev.desktop.manager.ManagerResponseDecoder;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.dev.desktop.http.JsonFields.instantOrNull;
import static com.dev.desktop.http.JsonFields.requireArray;

/** Blocking operations of the assigned analyst. Call outside the JavaFX application thread. */
public class AnalystApiClient {
    private static final String CAMPAIGNS_PATH = "/campaigns";
    private static final String JSON_SENDER = "sender";
    private static final String JSON_RECIPIENT = "recipient";
    private static final String JSON_STATUS = "status";
    private static final String JSON_SENT_AT = "sentAt";
    private static final String INVALID_DELIVERY_RESPONSE = "The server returned invalid delivery data.";

    private static final ApiErrorMessages ERRORS = new ApiErrorMessages(
            "Enter a valid sender address. The campaign template also needs a subject and HTML body.",
            "Only the assigned analyst can operate this campaign.",
            "This campaign no longer exists. Refresh the list.",
            "This action is not available now: the campaign status may have changed, "
                    + "or the organization has no Gmail connection. Refresh and try again.");

    private final SessionApiClient api;
    private final ManagerResponseDecoder decoder = new ManagerResponseDecoder();

    public AnalystApiClient() {
        this(new ApiHttpClient());
    }

    public AnalystApiClient(URI backendUri) {
        this(new ApiHttpClient(backendUri));
    }

    private AnalystApiClient(ApiHttpClient http) {
        api = new SessionApiClient(http, ERRORS);
    }

    /** The backend lists only the campaigns assigned to the signed-in analyst. */
    public List<Campaign> assignedCampaigns(LoginSession session) throws IOException, InterruptedException {
        List<Campaign> campaigns = new ArrayList<>();
        for (JsonNode node : requireArray(api.request(session, CAMPAIGNS_PATH, HttpMethod.GET, null))) {
            campaigns.add(decoder.readCampaign(node));
        }
        return List.copyOf(campaigns);
    }

    public void start(LoginSession session, long campaignId) throws IOException, InterruptedException {
        api.request(session, campaignPath(campaignId, "start"), HttpMethod.POST, null);
    }

    public void pause(LoginSession session, long campaignId) throws IOException, InterruptedException {
        api.request(session, campaignPath(campaignId, "pause"), HttpMethod.POST, null);
    }

    public void resume(LoginSession session, long campaignId) throws IOException, InterruptedException {
        api.request(session, campaignPath(campaignId, "resume"), HttpMethod.POST, null);
    }

    public void complete(LoginSession session, long campaignId) throws IOException, InterruptedException {
        api.request(session, campaignPath(campaignId, "complete"), HttpMethod.POST, null);
    }

    /** Queues one email per target; the backend sends them in the background and never resends an attempted one. */
    public void sendEmails(LoginSession session, long campaignId, String sender) throws IOException, InterruptedException {
        api.request(session, campaignPath(campaignId, "send"), HttpMethod.POST, Map.of(JSON_SENDER, sender));
    }

    /** Lists only the targets whose email has been queued. */
    public List<Delivery> deliveries(LoginSession session, long campaignId) throws IOException, InterruptedException {
        JsonNode body = api.request(session, campaignPath(campaignId, "deliveries"), HttpMethod.GET, null);
        List<Delivery> deliveries = new ArrayList<>();
        for (JsonNode node : requireArray(body)) {
            deliveries.add(readDelivery(node));
        }
        return List.copyOf(deliveries);
    }

    private static String campaignPath(long campaignId, String operation) {
        return CAMPAIGNS_PATH + "/" + campaignId + "/" + operation;
    }

    private static Delivery readDelivery(JsonNode node) throws ApiException {
        JsonNode recipient = node.path(JSON_RECIPIENT);
        if (!recipient.isTextual() || recipient.textValue().isBlank()) {
            throw new ApiException(INVALID_DELIVERY_RESPONSE);
        }
        try {
            return new Delivery(recipient.textValue(), DeliveryStatus.valueOf(node.path(JSON_STATUS).asText("")),
                    instantOrNull(node, JSON_SENT_AT));
        } catch (IllegalArgumentException exception) {
            throw new ApiException(INVALID_DELIVERY_RESPONSE);
        }
    }

    /** SENT means Gmail accepted the message; sentAt stays empty until then. */
    public record Delivery(String recipient, DeliveryStatus status, Instant sentAt) {}
}
