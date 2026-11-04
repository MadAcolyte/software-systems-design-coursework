package phishing_simulation.com.phishing_simulation_system.desktop.client;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class ClientAuthenticationTest {
    private static final URI ORIGIN = URI.create("http://localhost:8080");
    private static final Map<String, List<String>> COOKIE_HEADERS =
            Map.of("Set-Cookie", List.of("JSESSIONID=session; Path=/"));

    @Test
    void clearingAuthenticationAllowsAnotherSession() throws Exception {
        var authentication = new ClientAuthentication();
        authentication.validateAndStoreSession(FakeDesktopClient.view("a", "ANALYST"));
        authentication.put(ORIGIN, COOKIE_HEADERS);

        authentication.clearAuthentication();

        assertNull(authentication.csrfToken());
        assertTrue(authentication.getCookieStore().getCookies().isEmpty());
        authentication.validateAndStoreSession(FakeDesktopClient.view("b", "ANALYST"));
        assertEquals("token-b", authentication.csrfToken());
    }

    @Test
    void callbacksWaitingDuringCloseCannotRestoreCredentials() throws Exception {
        var authentication = new ClientAuthentication();
        authentication.validateAndStoreSession(FakeDesktopClient.view("a", "ANALYST"));
        authentication.put(ORIGIN, COOKIE_HEADERS);
        var ready = new CountDownLatch(2);

        try (var callbacks = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Future<?> cookieCallback;
            java.util.concurrent.Future<?> sessionCallback;
            synchronized (authentication) {
                cookieCallback = callbacks.submit(() -> {
                    ready.countDown();
                    authentication.put(ORIGIN, COOKIE_HEADERS);
                    return null;
                });
                sessionCallback = callbacks.submit(() -> {
                    ready.countDown();
                    assertThrows(IllegalStateException.class, () -> authentication.validateAndStoreSession(
                            FakeDesktopClient.view("b", "ANALYST")));
                });
                assertTrue(ready.await(5, TimeUnit.SECONDS));
                authentication.close();
            }

            cookieCallback.get(5, TimeUnit.SECONDS);
            sessionCallback.get(5, TimeUnit.SECONDS);
        }

        assertTrue(authentication.getCookieStore().getCookies().isEmpty());
        assertTrue(authentication.get(ORIGIN, Map.of()).isEmpty());
        assertThrows(IllegalStateException.class, authentication::csrfToken);
    }
}
