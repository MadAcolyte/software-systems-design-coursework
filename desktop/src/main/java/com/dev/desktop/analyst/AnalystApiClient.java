package com.dev.desktop.analyst;

import com.dev.desktop.Constants;
import com.dev.desktop.auth.AuthenticationException;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.http.ApiHttpClient;
import com.dev.desktop.http.HttpMethod;
import com.dev.desktop.manager.CampaignSummary.DeliveryStatus;
import com.dev.desktop.manager.ManagerApiClient.ApiException;
import com.dev.desktop.manager.ManagerApiClient.Campaign;
import com.dev.desktop.manager.ManagerResponseDecoder;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Blocking operations of the assigned analyst. Call outside the JavaFX application thread. */
public class AnalystApiClient {
    private static final String CAMPAIGNS_PATH = "/campaigns";
    private static final int HTTP_ACCEPTED = 202;
    private static final int HTTP_FORBIDDEN = 403;
    private static final int HTTP_NOT_FOUND = 404;
    private static final int HTTP_CONFLICT = 409;
    private static final String JSON_SENDER = "sender";
    private static final String JSON_RECIPIENT = "recipient";
    private static final String JSON_STATUS = "status";
    private static final String JSON_SENT_AT = "sentAt";
    private static final String INVALID_SEND_REQUEST =
            "Enter a valid sender address. The campaign template also needs a subject and HTML body.";
    private static final String ANALYST_ACCESS_DENIED = "Only the assigned analyst can operate this campaign.";
    private static final String CAMPAIGN_NOT_FOUND = "This campaign no longer exists. Refresh the list.";
    private static final String ACTION_NOT_AVAILABLE = "This action is not available now: the campaign status may "
            + "have changed, or the organization has no Gmail connection. Refresh and try again.";
    private static final String ANALYST_REQUEST_FAILED = "The server could not complete the operation. Please try again.";
    private static final String INVALID_DELIVERY_RESPONSE = "The server returned invalid delivery data.";

    private final ApiHttpClient httpClient;
    private final ManagerResponseDecoder decoder = new ManagerResponseDecoder();

    public AnalystApiClient() {
        httpClient = new ApiHttpClient();
    }

    public AnalystApiClient(URI backendUri) {
        httpClient = new ApiHttpClient(backendUri);
    }

    /** The backend lists only the campaigns assigned to the signed-in analyst. */
    public List<Campaign> assignedCampaigns(LoginSession session) throws IOException, InterruptedException {
        List<Campaign> campaigns = new ArrayList<>();
        JsonNode body = decoder.readJson(request(session, CAMPAIGNS_PATH, HttpMethod.GET, null));
        for (JsonNode node : decoder.requireArray(body)) {
            campaigns.add(decoder.readCampaign(node));
        }
        return List.copyOf(campaigns);
    }

    public void start(LoginSession session, long campaignId) throws IOException, InterruptedException {
        request(session, campaignPath(campaignId, "start"), HttpMethod.POST, null);
    }

    public void pause(LoginSession session, long campaignId) throws IOException, InterruptedException {
        request(session, campaignPath(campaignId, "pause"), HttpMethod.POST, null);
    }

    public void resume(LoginSession session, long campaignId) throws IOException, InterruptedException {
        request(session, campaignPath(campaignId, "resume"), HttpMethod.POST, null);
    }

    public void complete(LoginSession session, long campaignId) throws IOException, InterruptedException {
        request(session, campaignPath(campaignId, "complete"), HttpMethod.POST, null);
    }

    /** Queues one email per target; the backend sends them in the background and never resends an attempted one. */
    public void sendEmails(LoginSession session, long campaignId, String sender) throws IOException, InterruptedException {
        request(session, campaignPath(campaignId, "send"), HttpMethod.POST, Map.of(JSON_SENDER, sender));
    }

    /** Lists only the targets whose email has been queued. */
    public List<Delivery> deliveries(LoginSession session, long campaignId) throws IOException, InterruptedException {
        JsonNode body = decoder.readJson(request(session, campaignPath(campaignId, "deliveries"), HttpMethod.GET, null));
        List<Delivery> deliveries = new ArrayList<>();
        for (JsonNode node : decoder.requireArray(body)) {
            deliveries.add(readDelivery(node));
        }
        return List.copyOf(deliveries);
    }

    private static String campaignPath(long campaignId, String operation) {
        return CAMPAIGNS_PATH + "/" + campaignId + "/" + operation;
    }

    /** Returns the response body; lifecycle and send responses have none. */
    private String request(LoginSession session, String path, HttpMethod method, Object body)
            throws IOException, InterruptedException {
        if (!session.expiresAt().isAfter(Instant.now())) {
            throw new AuthenticationException(Constants.SESSION_EXPIRED);
        }
        HttpResponse<String> response = httpClient.sendAuthenticated(path, method, body, session.accessToken());

        // Use known messages instead of displaying internal details from a server error body.
        return switch (response.statusCode()) {
            case Constants.HTTP_OK, HTTP_ACCEPTED -> response.body();
            case Constants.HTTP_UNAUTHORIZED -> throw new AuthenticationException(Constants.SESSION_EXPIRED);
            case Constants.HTTP_BAD_REQUEST -> throw new ApiException(INVALID_SEND_REQUEST);
            case HTTP_FORBIDDEN -> throw new ApiException(ANALYST_ACCESS_DENIED);
            case HTTP_NOT_FOUND -> throw new ApiException(CAMPAIGN_NOT_FOUND);
            case HTTP_CONFLICT -> throw new ApiException(ACTION_NOT_AVAILABLE);
            default -> throw new ApiException(ANALYST_REQUEST_FAILED);
        };
    }

    private Delivery readDelivery(JsonNode node) throws ApiException {
        JsonNode recipient = node.path(JSON_RECIPIENT);
        JsonNode sentAt = node.path(JSON_SENT_AT);
        if (!recipient.isTextual() || recipient.textValue().isBlank()) {
            throw new ApiException(INVALID_DELIVERY_RESPONSE);
        }
        try {
            return new Delivery(recipient.textValue(), DeliveryStatus.valueOf(node.path(JSON_STATUS).asText("")),
                    sentAt.isNull() || sentAt.isMissingNode() ? null : Instant.parse(sentAt.asText()));
        } catch (IllegalArgumentException | DateTimeParseException exception) {
            throw new ApiException(INVALID_DELIVERY_RESPONSE);
        }
    }

    /** SENT means Gmail accepted the message; sentAt stays empty until then. */
    public record Delivery(String recipient, DeliveryStatus status, Instant sentAt) {}
}
