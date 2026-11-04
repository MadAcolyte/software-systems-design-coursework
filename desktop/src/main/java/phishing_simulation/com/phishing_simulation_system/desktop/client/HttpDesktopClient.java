package phishing_simulation.com.phishing_simulation_system.desktop.client;

import com.google.gson.Gson;
import phishing_simulation.com.phishing_simulation_system.desktop.api.ApiException;
import phishing_simulation.com.phishing_simulation_system.desktop.api.SessionDto;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.RejectedExecutionException;

public final class HttpDesktopClient implements DesktopClient {
    private static final String SESSION_PATH = "/api/session";
    private static final String LOGIN_PATH = SESSION_PATH + "/login";
    private static final String LOGOUT_PATH = SESSION_PATH + "/logout";
    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");

    private final Gson json;
    private final JsonResponseDecoder responses;
    private final ClientAuthentication authentication;
    private final ExecutorService workers;
    private final Set<CompletableFuture<?>> pending = ConcurrentHashMap.newKeySet();
    private final HttpClient http;
    private final URI backendOrigin;
    private final Duration requestTimeout;
    private final Object lifecycle = new Object();
    private boolean closed;

    /** Takes ownership of the HTTP client, authentication state, and executor. */
    HttpDesktopClient(HttpDesktopClientConfig config, Gson json, ClientAuthentication authentication,
                      HttpClient http, ExecutorService workers) {
        this.json = Objects.requireNonNull(json, "json");
        this.responses = new JsonResponseDecoder(json);
        this.authentication = Objects.requireNonNull(authentication, "authentication");
        this.http = Objects.requireNonNull(http, "http");
        this.workers = Objects.requireNonNull(workers, "workers");
        this.backendOrigin = config.backendOrigin();
        this.requestTimeout = config.requestTimeout();
    }

    @Override
    public CompletionStage<SessionDto> login(String organization, String email, String password) {
        return request("POST", LOGIN_PATH, new Login(organization, email, password), SessionDto.class)
                .thenCompose(session -> {
                    authentication.validateAndStoreSession(session);
                    return currentSession();
                });
    }

    @Override
    public CompletionStage<SessionDto> currentSession() {
        return request("GET", SESSION_PATH, null, SessionDto.class)
                .thenApply(session -> {
                    authentication.validateAndStoreSession(session);
                    return session;
                });
    }

    @Override
    public CompletionStage<Void> logout() {
        return request("POST", LOGOUT_PATH, null, Void.class)
                .whenComplete((ignored, error) -> authentication.clearAuthentication());
    }

    @Override
    public <T> CompletionStage<T> request(String method, String path, Object body, Class<T> responseType) {
        CompletableFuture<T> future;
        synchronized (lifecycle) {
            if (closed) {
                return CompletableFuture.failedFuture(new IllegalStateException("Client closed"));
            }
            try {
                validatePath(path);
                Objects.requireNonNull(responseType, "responseType");
                String verb = method.toUpperCase(Locale.ROOT);
                String payload = body == null ? null : json.toJson(body);
                var result = new CompletableFuture<T>();
                var task = new FutureTask<Void>(() -> {
                    if (!result.isCancelled()) {
                        try {
                            result.complete(executeRequest(verb, path, payload, responseType));
                        } catch (Throwable error) {
                            result.completeExceptionally(error);
                        }
                    }
                    return null;
                });
                result.whenComplete((value, error) -> {
                    pending.remove(result);
                    if (result.isCancelled() && SAFE_METHODS.contains(verb)) {
                        task.cancel(true);
                        if (workers instanceof ThreadPoolExecutor pool) pool.remove(task);
                    }
                });
                pending.add(result);
                try {
                    workers.execute(task);
                } catch (RejectedExecutionException error) {
                    pending.remove(result);
                    throw error;
                }
                future = result;
            } catch (RejectedExecutionException cause) {
                return CompletableFuture.failedFuture(failure("BUSY",
                        "Too many pending requests. Please try again.", cause));
            } catch (RuntimeException cause) {
                return CompletableFuture.failedFuture(cause);
            }
        }
        future.whenComplete((value, error) -> pending.remove(future));
        return future;
    }

    private static void validatePath(String path) {
        // Keep session cookies and CSRF tokens on the configured API origin only.
        if (path == null || !path.startsWith("/api/") || path.contains("..")
                || path.contains("#") || path.contains("\\")) {
            throw new IllegalArgumentException("An absolute /api/ path is required");
        }
    }

    private <T> T executeRequest(String method, String path, String payload, Class<T> responseType) {
        try {
            return exchange(method, path, payload, responseType, true);
        } catch (HttpTimeoutException cause) {
            throw failure("TIMEOUT", "The backend request timed out. Please try again.", cause);
        } catch (IOException cause) {
            throw failure("UNAVAILABLE",
                    "Cannot reach the backend. Check the backend address and connection.", cause);
        } catch (InterruptedException cause) {
            Thread.currentThread().interrupt();
            var cancellation = new CancellationException("Request cancelled");
            cancellation.initCause(cause);
            throw cancellation;
        }
    }

    private <T> T exchange(String method, String path, String payload, Class<T> responseType,
                           boolean allowCsrfRefresh) throws IOException, InterruptedException {
        HttpResponse<String> response = sendRequest(method, path, payload);
        if (response.statusCode() >= 200 && response.statusCode() < 300) {
            return responses.decodeResponse(response, responseType);
        }
        ApiException error = responses.decodeApiError(response);
        if (error.status() == 401) {
            authentication.clearAuthentication();
        }
        if (allowCsrfRefresh && shouldRefreshCsrf(method, path, error)) {
            SessionDto session = exchange("GET", SESSION_PATH, null, SessionDto.class, false);
            authentication.validateAndStoreSession(session);
            return exchange(method, path, payload, responseType, false);
        }
        throw error;
    }

    private HttpResponse<String> sendRequest(String method, String path, String payload)
            throws IOException, InterruptedException {
        String csrfToken = authentication.csrfToken();
        var builder = HttpRequest.newBuilder(backendOrigin.resolve(path))
                .timeout(requestTimeout).header("Accept", "application/json");
        if (isMutation(method)) {
            builder.header("Content-Type", "application/json");
            if (csrfToken != null && !LOGIN_PATH.equals(path)) {
                builder.header("X-CSRF-Token", csrfToken);
            }
        }
        HttpRequest.BodyPublisher publisher = payload == null
                ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(payload);
        return http.send(builder.method(method, publisher).build(), HttpResponse.BodyHandlers.ofString());
    }

    private static boolean shouldRefreshCsrf(String method, String path, ApiException error) {
        return isMutation(method) && !LOGIN_PATH.equals(path)
                && error.status() == 403 && "CSRF_INVALID".equals(error.code());
    }

    private static boolean isMutation(String method) {
        return !SAFE_METHODS.contains(method);
    }

    private static ApiException failure(String code, String message, Throwable cause) {
        return new ApiException(0, code, message, Map.of(), null, cause);
    }

    @Override
    public void close() {
        List<CompletableFuture<?>> requests;
        synchronized (lifecycle) {
            if (closed) {
                return;
            }
            closed = true;
            authentication.close();
            requests = List.copyOf(pending);
        }
        // Cancel result stages; executor and HTTP shutdown stop the underlying work.
        requests.forEach(future -> future.cancel(false));
        workers.shutdownNow();
        http.shutdownNow();
    }

    boolean isClosed() {
        synchronized (lifecycle) {
            return closed && workers.isShutdown();
        }
    }

    private record Login(String organizationCode, String email, String password) {
        @Override
        public String toString() {
            return "Login[redacted]";
        }
    }
}
