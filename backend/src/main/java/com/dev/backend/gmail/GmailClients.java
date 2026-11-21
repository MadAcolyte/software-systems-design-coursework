package com.dev.backend.gmail;

import com.google.api.client.http.HttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.services.gmail.Gmail;

/** Builds a Gmail client for one access token, with the request settings shared by all callers. */
final class GmailClients {
    private GmailClients() {
    }

    static Gmail create(HttpTransport transport, String accessToken) {
        return new Gmail.Builder(transport, GsonFactory.getDefaultInstance(), request -> {
            request.getHeaders().setAuthorization("Bearer " + accessToken);
            GmailRequestSettings.apply(request);
            request.setFollowRedirects(false);
        }).setApplicationName("Phishing").build();
    }
}
