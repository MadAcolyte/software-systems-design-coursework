package phishing_simulation.com.phishing_simulation_system.desktop.client;

import java.net.URI;
import java.time.Duration;
import java.util.Objects;

public record HttpDesktopClientConfig(URI backendOrigin, Duration connectTimeout, Duration requestTimeout) {
    public HttpDesktopClientConfig {
        Objects.requireNonNull(backendOrigin, "backendOrigin");
        String scheme = backendOrigin.getScheme();
        if (!("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                || backendOrigin.getHost() == null || backendOrigin.getUserInfo() != null
                || backendOrigin.getQuery() != null || backendOrigin.getFragment() != null
                || !(backendOrigin.getPath().isEmpty() || backendOrigin.getPath().equals("/"))) {
            throw new IllegalArgumentException(
                    "Backend URL must be an HTTP(S) origin, for example http://localhost:8080");
        }
        requirePositive(connectTimeout, "connectTimeout");
        requirePositive(requestTimeout, "requestTimeout");
    }

    private static void requirePositive(Duration timeout, String name) {
        Objects.requireNonNull(timeout, name);
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
    }
}
