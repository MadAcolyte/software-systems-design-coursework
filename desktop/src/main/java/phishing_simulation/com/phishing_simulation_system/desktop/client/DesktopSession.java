package phishing_simulation.com.phishing_simulation_system.desktop.client;

import phishing_simulation.com.phishing_simulation_system.desktop.api.ApiException;
import phishing_simulation.com.phishing_simulation_system.desktop.api.SessionDto;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Owns the desktop identity, client lifecycle, and session-scoped requests.
 * All methods run on the UI thread, except that request handles may be closed from any thread.
 * Asynchronous completions are dispatched through the supplied UI executor.
 */
public final class DesktopSession implements AutoCloseable {
    private static final System.Logger LOG = System.getLogger(DesktopSession.class.getName());

    public record State(SessionDto.User user, boolean busy, String message) {}

    private final Supplier<DesktopClient> factory;
    private final Executor ui;
    // Includes clients still awaiting logout so application shutdown can close them too.
    private final Set<DesktopClient> clients = new HashSet<>();
    private final List<Runnable> clearActions = new ArrayList<>();
    private Consumer<State> listener = state -> {};
    private DesktopClient client;
    private SessionDto.User user;
    // Each reset invalidates requests and UI completions belonging to the previous identity.
    private long generation;
    private int pending;
    private String message = "";
    private boolean closed;

    public DesktopSession(Supplier<DesktopClient> factory, Executor ui) {
        this.factory = Objects.requireNonNull(factory);
        this.ui = Objects.requireNonNull(ui);
    }

    public void listen(Consumer<State> listener) {
        this.listener = listener;
        publish();
    }

    public State state() {
        return new State(user, pending > 0, message);
    }

    /** Registers cleanup on identity changes; close the registration on the UI thread to remove it. */
    public AutoCloseable onClear(Runnable action) {
        clearActions.add(action);
        return () -> clearActions.remove(action);
    }

    public void login(String organization, String email, String password) {
        if (closed) return;
        reset();
        if (client != null) dispose(client);
        client = null;
        try {
            client = factory.get();
            clients.add(client);
        } catch (RuntimeException e) {
            message = SessionErrorMessages.INVALID_BACKEND_URL;
            publish();
            return;
        }
        execute(api -> api.login(organization, email, password), view -> user = view.user());
    }

    public <T> AutoCloseable execute(Function<DesktopClient, CompletionStage<T>> operation, Consumer<T> success) {
        return execute(operation, success, ignored -> {});
    }

    public <T> AutoCloseable execute(Function<DesktopClient, CompletionStage<T>> operation, Consumer<T> success,
                                    Consumer<Throwable> failureHandler) {
        if (closed || client == null) throw new IllegalStateException("No active client");
        long expected = generation;
        var active = new AtomicBoolean(true);
        pending++;
        message = "";
        publish();

        CompletionStage<T> stage;
        try {
            stage = operation.apply(client);
        } catch (RuntimeException e) {
            stage = CompletableFuture.failedFuture(e);
        }
        stage.whenComplete((value, failure) -> ui.execute(
                () -> handleCompletion(expected, active, value, failure, success, failureHandler)));
        return () -> active.set(false);
    }

    public <T> AutoCloseable executeRead(Function<ReadClient, CompletionStage<T>> operation,
                                         Consumer<T> success, Consumer<Throwable> failureHandler) {
        if (closed || client == null) throw new IllegalStateException("No active client");
        var reads = new ReadRequests(client);
        AutoCloseable delivery = execute(ignored -> {
            try {
                return operation.apply(reads);
            } catch (RuntimeException error) {
                reads.close();
                throw error;
            } finally {
                reads.seal();
            }
        }, success, failureHandler);
        return () -> {
            delivery.close();
            reads.close();
        };
    }

    private <T> void handleCompletion(long expected, AtomicBoolean active, T value, Throwable failure,
                                      Consumer<T> success, Consumer<Throwable> failureHandler) {
        // Check before decrementing: an old completion must not change the new session's busy count.
        if (closed || generation != expected) return;
        pending--;
        try {
            if (failure == null) {
                if (active.get()) {
                    try {
                        success.accept(value);
                    } catch (RuntimeException error) {
                        LOG.log(System.Logger.Level.ERROR,
                                "Desktop response callback failed: " + error.getClass().getName());
                        handleFailure(new ApiException(0, "INVALID_RESPONSE",
                                "The response could not be displayed. Refresh to try again.", java.util.Map.of(), null),
                                true, failureHandler);
                    }
                }
            } else {
                handleFailure(unwrap(failure), active.get(), failureHandler);
            }
        } finally {
            // A screen callback can throw after the request has already finished.
            publish();
        }
    }

    private void handleFailure(Throwable error, boolean active, Consumer<Throwable> failureHandler) {
        // A current-session 401 invalidates the identity even if the originating screen was disposed.
        if (error instanceof ApiException api && api.status() == 401 && user != null) {
            expireSession();
        } else if (active) {
            message = SessionErrorMessages.describe(error);
            try {
                failureHandler.accept(error);
            } catch (RuntimeException callbackError) {
                LOG.log(System.Logger.Level.ERROR,
                        "Desktop error callback failed: " + callbackError.getClass().getName());
            }
        }
    }

    private void expireSession() {
        DesktopClient expired = client;
        client = null;
        reset();
        dispose(expired);
        message = SessionErrorMessages.SESSION_EXPIRED;
    }

    public void logout() {
        if (closed) return;
        DesktopClient old = client;
        client = null;
        reset();
        if (old == null) {
            publish();
            return;
        }
        long expected = generation;
        pending = 1;
        publish();

        CompletionStage<Void> stage;
        try {
            stage = old.logout();
        } catch (RuntimeException e) {
            stage = CompletableFuture.failedFuture(e);
        }
        stage.whenComplete((ignored, failure) -> ui.execute(
                () -> handleLogoutCompletion(old, expected, failure)));
    }

    private void handleLogoutCompletion(DesktopClient old, long expected, Throwable failure) {
        // Always release the old transport, even if another account has since logged in.
        dispose(old);
        if (closed || generation != expected) return;
        pending = 0;
        Throwable error = failure == null ? null : unwrap(failure);
        message = error == null || error instanceof ApiException api && api.status() == 401
                ? SessionErrorMessages.LOGGED_OUT : SessionErrorMessages.logoutFailure(error);
        publish();
    }

    private void reset() {
        generation++;
        user = null;
        pending = 0;
        message = "";
        // Screen cleanup may unregister itself, so iterate over a snapshot.
        for (Runnable action : List.copyOf(clearActions)) {
            try {
                action.run();
            } catch (RuntimeException error) {
                // One broken screen must not prevent other screens or the client from being cleared.
                LOG.log(System.Logger.Level.WARNING, "A session cleanup callback failed.", error);
            }
        }
    }

    private void dispose(DesktopClient api) {
        try {
            phishing_simulation.com.phishing_simulation_system.desktop.common.ScreenLifecycle.dispose(api);
        } finally {
            clients.remove(api);
        }
    }

    private void publish() {
        listener.accept(state());
    }

    static Throwable unwrap(Throwable error) {
        while ((error instanceof CompletionException || error instanceof ExecutionException) && error.getCause() != null)
            error = error.getCause();
        return error;
    }

    @Override
    public void close() {
        closed = true;
        reset();
        List.copyOf(clients).forEach(this::dispose);
        client = null;
        clearActions.clear();
    }
}
