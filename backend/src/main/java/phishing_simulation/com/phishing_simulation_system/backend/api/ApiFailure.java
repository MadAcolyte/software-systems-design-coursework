package phishing_simulation.com.phishing_simulation_system.backend.api;

import java.util.Map;

public final class ApiFailure extends RuntimeException {
    final int status;
    final String code;
    final Map<String, String> fields;

    public ApiFailure(int status, String code, String message) {
        this(status, code, message, Map.of());
    }

    public ApiFailure(int status, String code, String message, Map<String, String> fields) {
        super(message);
        this.status = status;
        this.code = code;
        this.fields = Map.copyOf(fields);
    }
}
