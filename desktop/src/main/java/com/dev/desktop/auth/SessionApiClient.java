package com.dev.desktop.auth;

import com.dev.desktop.api.ApiErrorMessages;
import com.dev.desktop.api.ApiException;
import com.dev.desktop.api.ApiHttpClient;
import com.dev.desktop.api.HttpMethod;
import com.dev.desktop.api.HttpStatus;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.time.Instant;

/**
 * Sends JSON requests as the signed-in user and turns every failure into a message the UI may show:
 * an expired session or a 401 becomes {@link AuthenticationException}, other failures {@link ApiException}.
 * Every feature's API client sends its requests through this class.
 * Blocking; call outside the JavaFX application thread.
 */
public final class SessionApiClient {
    private final ApiHttpClient http;
    private final ApiErrorMessages messages;
    private final ObjectMapper mapper = new ObjectMapper();

    public SessionApiClient(ApiHttpClient http, ApiErrorMessages messages) {
        this.http = http;
        this.messages = messages;
    }

    /** @return the parsed response body; an empty body, such as a 204 reply, becomes an empty object */
    public JsonNode request(LoginSession session, String path, HttpMethod method, Object body)
            throws IOException, InterruptedException {
        return decode(send(session, path, method, body));
    }

    /** Like a GET {@link #request}, but returns null for 404 so the caller can tell "absent" from "failed". */
    public JsonNode getOrNull(LoginSession session, String path) throws IOException, InterruptedException {
        HttpResponse<String> response = send(session, path, HttpMethod.GET, null);
        if (response.statusCode() == HttpStatus.NOT_FOUND) {
            return null;
        }
        return decode(response);
    }

    private HttpResponse<String> send(LoginSession session, String path, HttpMethod method, Object body)
            throws IOException, InterruptedException {
        // An expired token would only earn a 401, so stop before the request leaves the desktop.
        if (!session.expiresAt().isAfter(Instant.now())) {
            throw new AuthenticationException(ApiErrorMessages.SESSION_EXPIRED);
        }
        return http.sendAuthenticated(path, method, body, session.accessToken());
    }

    /** @throws AuthenticationException for 401; {@link ApiException} for every other failure */
    private JsonNode decode(HttpResponse<String> response) throws IOException {
        int status = response.statusCode();
        if (HttpStatus.isSuccess(status)) {
            return parse(response.body());
        }
        // Use known messages; a server error body may contain internal details.
        throw switch (status) {
            case HttpStatus.UNAUTHORIZED -> new AuthenticationException(ApiErrorMessages.SESSION_EXPIRED);
            case HttpStatus.BAD_REQUEST -> new ApiException(messages.invalidInput());
            case HttpStatus.FORBIDDEN -> new ApiException(messages.accessDenied());
            case HttpStatus.NOT_FOUND -> new ApiException(messages.notFound());
            case HttpStatus.CONFLICT -> new ApiException(messages.conflict());
            default -> new ApiException(ApiErrorMessages.REQUEST_FAILED);
        };
    }

    private JsonNode parse(String body) throws ApiException {
        if (body == null || body.isBlank()) {
            return mapper.createObjectNode();
        }
        try {
            return mapper.readTree(body);
        } catch (IOException exception) {
            throw new ApiException(ApiErrorMessages.INVALID_RESPONSE);
        }
    }
}
