package phishing_simulation.com.phishing_simulation_system.desktop.client;

import org.junit.jupiter.api.Test;
import phishing_simulation.com.phishing_simulation_system.desktop.api.ApiException;

import java.util.Map;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SessionErrorMessagesTest {
    @Test
    void apiMessageWithoutOptionalDetailsStaysUnchanged() {
        var error = new ApiException(401, "INVALID_CREDENTIALS", "Invalid credentials", Map.of(), null);
        assertEquals("Invalid credentials", SessionErrorMessages.describe(error));
    }

    @Test
    void validationDetailsAndReferenceAreIncluded() {
        var error = new ApiException(400, "VALIDATION", "Invalid input", Map.of("email", "required"), "ref-123");
        assertEquals("Invalid input email: required Reference: ref-123", SessionErrorMessages.describe(error));
    }

    @Test
    void cancellationAndUnexpectedFailuresUseSafeMessages() {
        assertEquals("Request cancelled.", SessionErrorMessages.describe(new CancellationException()));
        assertEquals("The request could not be completed. Please try again.",
                SessionErrorMessages.describe(new IllegalStateException("Internal detail")));
    }

    @Test
    void logoutFailureExplainsLocalSessionWasCleared() {
        var error = new ApiException(0, "TIMEOUT", "Request timed out", Map.of(), null);
        assertEquals("Local session cleared. Backend logout failed: Request timed out",
                SessionErrorMessages.logoutFailure(error));
    }
}
