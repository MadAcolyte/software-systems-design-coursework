package phishing_simulation.com.phishing_simulation_system.desktop.client;

import phishing_simulation.com.phishing_simulation_system.desktop.api.ApiException;

import java.util.concurrent.CancellationException;


final class SessionErrorMessages {
    static final String INVALID_BACKEND_URL =
            "Check the configured backend URL. Use an HTTP(S) address such as http://localhost:8080.";
    static final String SESSION_EXPIRED = "Your session has expired. Please log in again.";
    static final String LOGGED_OUT = "Logged out.";

    private SessionErrorMessages() {
    }

    static String describe(Throwable error) {
        if (error instanceof ApiException api) {
            return phishing_simulation.com.phishing_simulation_system.desktop.common.ErrorMessages.describe(api, "");
        }
        return error instanceof CancellationException
                ? "Request cancelled."
                : "The request could not be completed. Please try again.";
    }

    static String logoutFailure(Throwable error) {
        return "Local session cleared. Backend logout failed: " + describe(error);
    }
}
