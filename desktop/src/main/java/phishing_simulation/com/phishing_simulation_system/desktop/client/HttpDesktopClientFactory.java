package phishing_simulation.com.phishing_simulation_system.desktop.client;

import com.google.gson.Gson;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class HttpDesktopClientFactory {
    private static final int WORKER_COUNT = 2;
    private static final int REQUEST_QUEUE_CAPACITY = 32;
    private static final String DEFAULT_BACKEND_URL = "http://localhost:8080";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);

    private HttpDesktopClientFactory() {}

    public static HttpDesktopClient configured() {
        String url = System.getProperty("mvp.backend.url",
                System.getenv().getOrDefault("MVP_BACKEND_URL", DEFAULT_BACKEND_URL));
        return create(new HttpDesktopClientConfig(URI.create(url), CONNECT_TIMEOUT, REQUEST_TIMEOUT));
    }

    public static HttpDesktopClient create(HttpDesktopClientConfig config) {
        Objects.requireNonNull(config, "config");
        ClientAuthentication authentication = new ClientAuthentication();
        HttpClient http = HttpClient.newBuilder()
                .cookieHandler(authentication)
                .connectTimeout(config.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        var workers = new ThreadPoolExecutor(WORKER_COUNT, WORKER_COUNT, 0, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(REQUEST_QUEUE_CAPACITY), runnable -> {
                    Thread thread = new Thread(runnable, "desktop-api");
                    thread.setDaemon(true);
                    return thread;
                }, new ThreadPoolExecutor.AbortPolicy());
        return new HttpDesktopClient(config, new Gson(), authentication, http, workers);
    }
}
