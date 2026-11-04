package phishing_simulation.com.phishing_simulation_system.desktop.api;

import java.util.Map;

public final class ApiException extends RuntimeException {
    private final int status;
    private final String code;
    private final Map<String, String> fieldErrors;
    private final String correlationId;

    public ApiException(int status, String code, String message, Map<String, String> fieldErrors, String correlationId) {
        this(status, code, message, fieldErrors, correlationId, null);
    }

    public ApiException(int status, String code, String message, Map<String, String> fieldErrors,
                        String correlationId, Throwable cause) {
        super(message, cause);
        this.status = status;
        this.code = code;
        this.fieldErrors = fieldErrors == null ? Map.of() : Map.copyOf(fieldErrors);
        this.correlationId = correlationId;
    }
    public int status() {
        return status;
    }
    public String code() {
        return code;
    }
    public Map<String, String> fieldErrors() {
        return fieldErrors;
    }
    public String correlationId() {
        return correlationId;
    }
}
