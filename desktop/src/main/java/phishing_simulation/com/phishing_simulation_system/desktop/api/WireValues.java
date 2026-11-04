package phishing_simulation.com.phishing_simulation_system.desktop.api;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

final class WireValues {
    private WireValues() {}

    static String required(String value, String field) {
        return Objects.requireNonNull(value, field);
    }

    static String timestamp(String value) {
        if (value != null) Instant.parse(value);
        return value;
    }

    static String requiredTimestamp(String value, String field) {
        return timestamp(required(value, field));
    }

    static <T> List<T> items(List<T> values) {
        return List.copyOf(Objects.requireNonNull(values, "items"));
    }
}
