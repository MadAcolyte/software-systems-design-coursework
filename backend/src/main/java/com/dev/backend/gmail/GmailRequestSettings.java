package com.dev.backend.gmail;

import com.google.api.client.http.HttpRequest;

final class GmailRequestSettings {
    private GmailRequestSettings() {}

    static void apply(HttpRequest request) {
        request.setConnectTimeout(5000);
        request.setReadTimeout(10000);
        request.setNumberOfRetries(0);
        request.setLoggingEnabled(false);
        request.setCurlLoggingEnabled(false);
    }
}
