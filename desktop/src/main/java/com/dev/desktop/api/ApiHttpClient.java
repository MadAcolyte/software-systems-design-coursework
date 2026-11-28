package com.dev.desktop.api;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Blocking JSON transport for desktop API clients.
 * Call outside the JavaFX thread; callers interpret HTTP statuses and response bodies.
 */
public final class ApiHttpClient {
    /** System property with the backend address, e.g. {@code -Dphishing.api.url=http://host:8080}. */
    public static final String API_URL_PROPERTY = "phishing.api.url";
    public static final String BEARER_TOKEN_TYPE = "Bearer";

    private static final String DEFAULT_API_URL = "http://localhost:8080";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);
    private static final String APPLICATION_JSON = "application/json";

    private final URI backendUri;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .build();
    private final ObjectMapper mapper = new ObjectMapper();

    public ApiHttpClient() {
        this(URI.create(System.getProperty(API_URL_PROPERTY, DEFAULT_API_URL)));
    }

    public ApiHttpClient(URI backendUri) {
        this.backendUri = backendUri;
    }

    public HttpResponse<String> send(String path, HttpMethod method, Object body)
            throws IOException, InterruptedException {
        return send(path, method, body, null);
    }

    /** Adds the token to this request only; session validity is the caller's responsibility. */
    public HttpResponse<String> sendAuthenticated(String path, HttpMethod method, Object body, String accessToken)
            throws IOException, InterruptedException {
        return send(path, method, body, BEARER_TOKEN_TYPE + " " + accessToken);
    }

    private HttpResponse<String> send(String path, HttpMethod method, Object body, String authorization)
            throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(backendUri.resolve(path))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", APPLICATION_JSON);
        if (authorization != null) {
            request.header("Authorization", authorization);
        }

        HttpRequest.BodyPublisher publisher = HttpRequest.BodyPublishers.noBody();
        if (body != null) {
            request.header("Content-Type", APPLICATION_JSON);
            publisher = HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body));
        }
        request.method(method.name(), publisher);
        return httpClient.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
