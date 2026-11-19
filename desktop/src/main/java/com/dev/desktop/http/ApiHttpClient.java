package com.dev.desktop.http;

import com.dev.desktop.Constants;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

/**
 * Blocking JSON transport for desktop API clients.
 * Call outside the JavaFX thread; callers interpret HTTP statuses and response bodies.
 */
public final class ApiHttpClient {
    private final URI backendUri;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Constants.CONNECT_TIMEOUT)
            .build();
    private final ObjectMapper mapper = new ObjectMapper();

    public ApiHttpClient() {
        this(URI.create(System.getProperty(Constants.API_URL_PROPERTY, Constants.DEFAULT_API_URL)));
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
        return send(path, method, body, Constants.BEARER_TOKEN_TYPE + " " + accessToken);
    }

    private HttpResponse<String> send(String path, HttpMethod method, Object body, String authorization)
            throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(backendUri.resolve(path))
                .timeout(Constants.REQUEST_TIMEOUT)
                .header(Constants.ACCEPT_HEADER, Constants.APPLICATION_JSON);
        if (authorization != null) {
            request.header(Constants.AUTHORIZATION_HEADER, authorization);
        }

        HttpRequest.BodyPublisher publisher = HttpRequest.BodyPublishers.noBody();
        if (body != null) {
            request.header(Constants.CONTENT_TYPE_HEADER, Constants.APPLICATION_JSON);
            publisher = HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body));
        }
        request.method(method.name(), publisher);
        return httpClient.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
