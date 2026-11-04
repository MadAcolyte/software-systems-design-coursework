package phishing_simulation.com.phishing_simulation_system.desktop.common;

import phishing_simulation.com.phishing_simulation_system.desktop.api.ApiException;

/** Formats only the transport's safe error projection, never raw response bodies. */
public final class ErrorMessages {
    private ErrorMessages() {}

    public static String describe(Throwable error, String fallback) {
        if (!(error instanceof ApiException api)) return fallback;
        String fields = String.join("; ", api.fieldErrors().entrySet().stream()
                .map(entry -> entry.getKey() + ": " + entry.getValue()).toList());
        return api.getMessage() + (fields.isEmpty() ? "" : " " + fields)
                + (api.correlationId() == null ? "" : " Reference: " + api.correlationId());
    }
}
