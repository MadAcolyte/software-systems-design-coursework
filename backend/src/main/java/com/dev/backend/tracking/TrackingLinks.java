package com.dev.backend.tracking;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.Base64;

/**
 * Builds the per-participant click-tracking link. Each participant gets an unguessable token; the
 * link points at this application's landing endpoint, which records the click and shows the training
 * page. Keeps the base URL in one place so the entity never needs to know it.
 */
@Component
public class TrackingLinks {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int TOKEN_BYTES = 24;
    private static final String LANDING_PATH = "/landing/";

    private final String baseUrl;

    public TrackingLinks(@Value("${app.base-url:http://localhost:8080}") String baseUrl) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    public String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public String linkForToken(String token) {
        return baseUrl + LANDING_PATH + token;
    }
}
