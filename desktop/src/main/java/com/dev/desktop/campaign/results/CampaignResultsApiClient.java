package com.dev.desktop.campaign.results;

import com.dev.desktop.api.ApiErrorMessages;
import com.dev.desktop.api.ApiHttpClient;
import com.dev.desktop.api.HttpMethod;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.auth.SessionApiClient;
import com.dev.desktop.campaign.Campaign;
import com.dev.desktop.campaign.CampaignResponseDecoder;
import com.dev.desktop.campaign.CampaignSummary;

import java.io.IOException;
import java.net.URI;
import java.util.List;

/**
 * Campaign statistics for managers and analysts; the backend lists only the campaigns each of them may see.
 * Blocking; call outside the JavaFX application thread.
 */
public class CampaignResultsApiClient {
    private static final String CAMPAIGNS_PATH = "/campaigns";
    private static final String SUMMARY_SUFFIX = "/summary";

    private static final ApiErrorMessages ERRORS = new ApiErrorMessages(
            ApiErrorMessages.REQUEST_FAILED,
            "You do not have permission to access this data.",
            ApiErrorMessages.NOT_FOUND,
            ApiErrorMessages.REQUEST_FAILED);

    private final SessionApiClient api;
    private final CampaignResponseDecoder decoder = new CampaignResponseDecoder();

    public CampaignResultsApiClient() {
        this(new ApiHttpClient());
    }

    public CampaignResultsApiClient(URI backendUri) {
        this(new ApiHttpClient(backendUri));
    }

    private CampaignResultsApiClient(ApiHttpClient http) {
        api = new SessionApiClient(http, ERRORS);
    }

    public List<Campaign> campaigns(LoginSession session) throws IOException, InterruptedException {
        return decoder.readCampaigns(api.request(session, CAMPAIGNS_PATH, HttpMethod.GET, null));
    }

    public CampaignSummary summary(LoginSession session, long campaignId) throws IOException, InterruptedException {
        String path = CAMPAIGNS_PATH + "/" + campaignId + SUMMARY_SUFFIX;
        return decoder.readSummary(api.request(session, path, HttpMethod.GET, null));
    }
}
