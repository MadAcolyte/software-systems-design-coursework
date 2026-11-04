package phishing_simulation.com.phishing_simulation_system.api;

import java.util.Map;

public record ApiError(String code, String message, Map<String, String> fieldErrors, String correlationId) {
    public ApiError {
        fieldErrors = Map.copyOf(fieldErrors);
    }
}
