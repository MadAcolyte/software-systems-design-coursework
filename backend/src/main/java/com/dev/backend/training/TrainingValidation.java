package com.dev.backend.training;

import com.dev.backend.error.InvalidInputException;

import java.net.URI;
import java.net.URISyntaxException;

/** Input rules shared by the training entities; a broken rule is the caller's invalid input (HTTP 400). */
final class TrainingValidation {
    private TrainingValidation() {
    }

    static int requireRatingScore(int score) {
        if (score < 1 || score > 5) {
            throw new InvalidInputException("Score must be between 1 and 5");
        }
        return score;
    }

    /** A blank URL is allowed and returned unchanged; a non-blank value must be an HTTP(S) URL. */
    static String requireOptionalHttpUrl(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            return value;
        }
        String url = value.strip();
        try {
            URI uri = new URI(url).parseServerAuthority();
            boolean httpScheme = "http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme());
            if (httpScheme && uri.getHost() != null && uri.getPort() <= 65535) {
                return url;
            }
        } catch (URISyntaxException ignored) {
            // Falls through to the shared error below.
        }
        throw new InvalidInputException(fieldName + " must be a valid HTTP or HTTPS URL");
    }
}
