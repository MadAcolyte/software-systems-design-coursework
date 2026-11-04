package phishing_simulation.com.phishing_simulation_system.desktop.client;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import phishing_simulation.com.phishing_simulation_system.desktop.api.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class DesktopSessionTest {
    private static final String MANAGER = "CYBERSECURITY_MANAGER";
    @Test void delayedLoginAndDataCannotCrossAccountsEvenWhenAlreadyQueuedOnUi() {
        var a = new FakeDesktopClient();
        var b = new FakeDesktopClient();
        var clients = new ArrayDeque<>(List.of(a, b));
        var ui = new ArrayDeque<Runnable>();
        var cleared = new AtomicInteger();
        try (var session = new DesktopSession(clients::remove, ui::add)) {
            session.onClear(cleared::incrementAndGet);
            session.login("a", "a@example.invalid", "secret");
            assertTrue(session.state().busy());
            a.login.complete(FakeDesktopClient.view("a", MANAGER));
            session.login("b", "b@example.invalid", "secret");
            assertTrue(a.closed);
            ui.remove().run(); // A's completion was queued before account switch.
            assertNull(session.state().user());
            b.login.complete(FakeDesktopClient.view("b", MANAGER));
            ui.remove().run();
            assertEquals("b", session.state().user().organizationCode());
            assertFalse(session.state().busy());
            assertEquals(2, cleared.get());
        }
        assertTrue(b.closed);
    }
    @Test void logoutClearsSelectionsAndRejectsLateDataAndLogoutErrorsInNewAccount() {
        var a = new FakeDesktopClient();
        var b = new FakeDesktopClient();
        var clients = new ArrayDeque<>(List.of(a, b));
        var selected = new AtomicReference<String>();
        try (var session = new DesktopSession(clients::remove, Runnable::run)) {
            session.onClear(() -> selected.set(null));
            session.login("a", "a", "x");
            a.login.complete(FakeDesktopClient.view("a", MANAGER));
            selected.set("a-private-selection");
            session.execute(api -> api.<String>request("GET", "/api/probe", null, String.class), selected::set);
            session.logout();
            assertNull(session.state().user());
            assertNull(selected.get());
            session.login("b", "b", "x");
            b.login.complete(FakeDesktopClient.view("b", MANAGER));
            a.response.complete("late private A data");
            a.logout.completeExceptionally(new IllegalStateException("late logout failure"));
            assertNull(selected.get());
            assertEquals("b", session.state().user().organizationCode());
            assertEquals("", session.state().message());
            assertFalse(session.state().busy());
        }
    }
    @Test void expiryClearsSessionButForbiddenPreservesItAndShowsSafeErrorDetails() throws Exception {
        var client = new FakeDesktopClient();
        try (var session = new DesktopSession(() -> client, Runnable::run)) {
            session.login("a", "a", "x");
            client.login.complete(FakeDesktopClient.view("a", MANAGER));
            session.execute(DesktopClient::currentSession, ignored -> fail("Failed request delivered data"));
            client.current.completeExceptionally(new ApiException(403, "FORBIDDEN", "No permission", Map.of("field", "invalid"), "ref-123"));
            assertNotNull(session.state().user());
            assertTrue(session.state().message().contains("field: invalid"));
            assertTrue(session.state().message().contains("ref-123"));
            client.current = new CompletableFuture<>();
            session.execute(DesktopClient::currentSession, ignored -> fail());
            client.current.completeExceptionally(new ApiException(401, "SESSION_EXPIRED", "Expired", Map.of(), null));
            assertNull(session.state().user());
            assertTrue(client.closed);
            assertTrue(session.state().message().contains("expired"));
            assertFalse(session.state().busy());
        }
    }
    @Test void disposedScreenAndApplicationShutdownIgnoreCompletionsAndCloseAllClients() throws Exception {
        var client = new FakeDesktopClient();
        var session = new DesktopSession(() -> client, Runnable::run);
        session.login("a", "a", "x");
        client.login.complete(FakeDesktopClient.view("a", MANAGER));
        var handle = session.execute(api -> api.<String>request("GET", "/api/probe", null, String.class), value -> fail());
        handle.close();
        client.response.complete("stale screen data");
        assertFalse(session.state().busy());
        session.execute(DesktopClient::currentSession, value -> fail());
        session.close();
        client.current.complete(FakeDesktopClient.view("a", MANAGER));
        assertTrue(client.closed);
        assertNull(session.state().user());
    }
    @Test void loginErrorsAreShownAndFailedLogoutStillClearsLocalIdentity() {
        var client = new FakeDesktopClient();
        try (var session = new DesktopSession(() -> client, Runnable::run)) {
            session.login("a", "a", "x");
            client.login.completeExceptionally(new ApiException(401, "INVALID_CREDENTIALS", "Invalid credentials", Map.of(), null));
            assertEquals("Invalid credentials", session.state().message());
            assertNull(session.state().user());
            session.logout();
            client.logout.completeExceptionally(new ApiException(0, "TIMEOUT", "Request timed out", Map.of(), null));
            assertTrue(session.state().message().contains("Backend logout failed"));
            assertTrue(client.closed);
        }
    }

    @Test
    void throwingSuccessCallbackStillPublishesFinishedState() {
        var client = new FakeDesktopClient();
        var ui = new ArrayDeque<Runnable>();
        var displayed = new AtomicReference<DesktopSession.State>();
        try (var session = new DesktopSession(() -> client, ui::add)) {
            session.listen(displayed::set);
            session.login("a", "a", "x");
            client.login.complete(FakeDesktopClient.view("a", MANAGER));
            ui.remove().run();

            var callbackFailure = new IllegalStateException("Broken screen callback");
            session.execute(api -> api.<String>request("GET", "/api/probe", null, String.class), value -> {
                throw callbackFailure;
            });
            client.response.complete("result");
            assertTrue(displayed.get().busy());
            assertDoesNotThrow(() -> ui.remove().run());
            assertFalse(displayed.get().busy());
            assertTrue(displayed.get().message().contains("could not be displayed"));
            assertNotNull(displayed.get().user());
        }
    }

    @Test
    void throwingFailureCallbackStillPublishesErrorAndFinishedState() {
        var client = new FakeDesktopClient();
        var ui = new ArrayDeque<Runnable>();
        var displayed = new AtomicReference<DesktopSession.State>();
        var deliveredError = new AtomicReference<Throwable>();
        try (var session = new DesktopSession(() -> client, ui::add)) {
            session.listen(displayed::set);
            session.login("a", "a", "x");
            client.login.complete(FakeDesktopClient.view("a", MANAGER));
            ui.remove().run();

            var callbackFailure = new IllegalStateException("Broken error callback");
            var apiError = new ApiException(403, "FORBIDDEN", "No permission", Map.of(), null);
            session.execute(DesktopClient::currentSession, ignored -> fail(), error -> {
                deliveredError.set(error);
                throw callbackFailure;
            });
            client.current.completeExceptionally(new CompletionException(apiError));
            assertDoesNotThrow(() -> ui.remove().run());
            assertSame(apiError, deliveredError.get());
            assertEquals("No permission", displayed.get().message());
            assertFalse(displayed.get().busy());
            assertNotNull(displayed.get().user());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"login", "logout", "expiry", "close"})
    void failingCleanupDoesNotPreventOtherCleanupOrClientDisposal(String transition) throws Exception {
        var a = new FakeDesktopClient();
        var b = new FakeDesktopClient();
        var clients = new ArrayDeque<>(List.of(a, b));
        var cleared = new AtomicInteger();
        try (var session = new DesktopSession(clients::remove, Runnable::run)) {
            session.login("a", "a", "x");
            a.login.complete(FakeDesktopClient.view("a", MANAGER));
            var failedRegistration = session.onClear(() -> {
                throw new IllegalStateException("Broken screen cleanup");
            });
            session.onClear(cleared::incrementAndGet);

            switch (transition) {
                case "login" -> {
                    session.login("b", "b", "x");
                    b.login.complete(FakeDesktopClient.view("b", MANAGER));
                }
                case "logout" -> {
                    session.logout();
                    a.logout.complete(null);
                }
                case "expiry" -> {
                    session.execute(DesktopClient::currentSession, ignored -> fail());
                    a.current.completeExceptionally(
                            new ApiException(401, "SESSION_EXPIRED", "Expired", Map.of(), null));
                }
                case "close" -> session.close();
                default -> throw new AssertionError("Unknown transition: " + transition);
            }

            assertEquals(1, cleared.get());
            assertTrue(a.closed);
            assertFalse(session.state().busy());
            if (transition.equals("login")) {
                assertEquals("b", session.state().user().organizationCode());
            } else {
                assertNull(session.state().user());
            }
            if (transition.equals("expiry")) {
                assertTrue(session.state().message().contains("expired"));
            }
            failedRegistration.close();
        }
    }

    @Test
    void disposedScreenStillAllowsCurrentSessionExpiry() throws Exception {
        var client = new FakeDesktopClient();
        var displayed = new AtomicReference<DesktopSession.State>();
        var callbacks = new AtomicInteger();
        try (var session = new DesktopSession(() -> client, Runnable::run)) {
            session.listen(displayed::set);
            session.login("a", "a", "x");
            client.login.complete(FakeDesktopClient.view("a", MANAGER));
            var handle = session.execute(DesktopClient::currentSession,
                    ignored -> callbacks.incrementAndGet(), error -> callbacks.incrementAndGet());
            handle.close();
            client.current.completeExceptionally(
                    new ApiException(401, "SESSION_EXPIRED", "Expired", Map.of(), null));

            assertEquals(0, callbacks.get());
            assertNull(displayed.get().user());
            assertFalse(displayed.get().busy());
            assertTrue(displayed.get().message().contains("expired"));
            assertTrue(client.closed);
        }
    }

    @Test
    void disposedRequestRemainsBusyUntilWorkCompletesWithoutCancellingIt() throws Exception {
        var client = new FakeDesktopClient();
        try (var session = new DesktopSession(() -> client, Runnable::run)) {
            session.login("a", "a", "x");
            client.login.complete(FakeDesktopClient.view("a", MANAGER));
            var handle = session.execute(api -> api.<String>request("GET", "/api/probe", null, String.class),
                    ignored -> fail(), error -> fail());
            handle.close();
            assertTrue(session.state().busy());
            assertFalse(client.response.isCancelled());
            client.response.complete("late result");
            assertFalse(session.state().busy());
        }
    }

    @Test
    void shutdownClosesBothCurrentClientAndClientAwaitingLogout() {
        var a = new FakeDesktopClient();
        var b = new FakeDesktopClient();
        var clients = new ArrayDeque<>(List.of(a, b));
        try (var session = new DesktopSession(clients::remove, Runnable::run)) {
            session.login("a", "a", "x");
            a.login.complete(FakeDesktopClient.view("a", MANAGER));
            session.logout();
            assertFalse(a.closed);
            session.login("b", "b", "x");
            b.login.complete(FakeDesktopClient.view("b", MANAGER));
            session.close();

            assertTrue(a.closed);
            assertTrue(b.closed);
            a.logout.completeExceptionally(new IllegalStateException("Late logout failure"));
            assertNull(session.state().user());
            assertFalse(session.state().busy());
            assertEquals("", session.state().message());
        }
    }
    @Test
    void closingReadGroupCancelsWorkAndSuppressesItsCallback() throws Exception {
        var client = new FakeDesktopClient();
        try (var session = new DesktopSession(() -> client, Runnable::run)) {
            session.login("a", "a", "x");
            client.login.complete(FakeDesktopClient.view("a", MANAGER));
            var handle = session.executeRead(api -> api.get("/api/probe", String.class),
                    value -> fail("Disposed read delivered a value"), error -> fail("Disposed read delivered an error"));
            handle.close();
            assertTrue(client.response.isCancelled());
            assertFalse(session.state().busy());
            assertEquals("", session.state().message());
        }
    }

}
