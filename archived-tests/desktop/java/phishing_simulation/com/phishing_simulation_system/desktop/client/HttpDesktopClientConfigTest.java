package phishing_simulation.com.phishing_simulation_system.desktop.client;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;

class HttpDesktopClientConfigTest {
    private static final URI ORIGIN = URI.create("http://localhost:8080");
    private static final Duration TIMEOUT = Duration.ofSeconds(1);

    @Test
    void rejectsAddressesThatAreNotHttpOrigins() {
        for (String address : List.of("ftp://localhost", "/api/session", "http://user:secret@localhost",
                "http://localhost/api", "http://localhost?query", "http://localhost#fragment")) {
            assertThrows(IllegalArgumentException.class,
                    () -> new HttpDesktopClientConfig(URI.create(address), TIMEOUT, TIMEOUT), address);
        }
    }

    @Test
    void requiresPositiveConnectAndRequestTimeouts() {
        for (Duration timeout : List.of(Duration.ZERO, Duration.ofSeconds(-1))) {
            assertThrows(IllegalArgumentException.class,
                    () -> new HttpDesktopClientConfig(ORIGIN, timeout, TIMEOUT));
            assertThrows(IllegalArgumentException.class,
                    () -> new HttpDesktopClientConfig(ORIGIN, TIMEOUT, timeout));
        }
    }
}
