package phishing_simulation.com.phishing_simulation_system.service.exception;

import java.util.Map;

/**
 * Safe field messages shared by application services and HTTP clients.
 */
public final class FieldValidationException extends IllegalArgumentException {
    private final Map<String, String> fields;

    public FieldValidationException(String field, String message) {
        super("Check the supplied fields");
        fields = Map.of(field, message);
    }

    public Map<String, String> fields() {
        return fields;
    }
}
