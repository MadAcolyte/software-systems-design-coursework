package com.dev.desktop.auth;

import com.dev.desktop.Constants;
import com.dev.desktop.http.ApiErrorMessages;
import com.dev.desktop.http.ApiException;
import com.dev.desktop.http.ApiHttpClient;
import com.dev.desktop.http.HttpMethod;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.time.Instant;

/**
 * Sends JSON requests as the signed-in user and turns every failure into a message the UI may show:
 * an expired session or a 401 becomes {@link AuthenticationException}, other failures {@link ApiException}.
 * Blocking; call outside the JavaFX application thread.
 */
public final class SessionApiClient {
    private static final int HTTP_FORBIDDEN = 403;
    private static final int HTTP_NOT_FOUND = 404;
    private static final int HTTP_CONFLICT = 409;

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
        if (response.statusCode() == HTTP_NOT_FOUND) {
            return null;
        }
        return decode(response);
    }

    private HttpResponse<String> send(LoginSession session, String path, HttpMethod method, Object body)
            throws IOException, InterruptedException {
        // An expired token would only earn a 401, so stop before the request leaves the desktop.
        if (!session.expiresAt().isAfter(Instant.now())) {
            throw new AuthenticationException(Constants.SESSION_EXPIRED);
        }
        return http.sendAuthenticated(path, method, body, session.accessToken());
    }

    /** @throws AuthenticationException for 401; {@link ApiException} for every other failure */
    private JsonNode decode(HttpResponse<String> response) throws IOException {
        int status = response.statusCode();
        if (status >= 200 && status < 300) {
            return parse(response.body());
        }
        // Use known messages; a server error body may contain internal details.
        throw switch (status) {
            case Constants.HTTP_UNAUTHORIZED -> new AuthenticationException(Constants.SESSION_EXPIRED);
            case Constants.HTTP_BAD_REQUEST -> new ApiException(messages.invalidInput());
            case HTTP_FORBIDDEN -> new ApiException(messages.accessDenied());
            case HTTP_NOT_FOUND -> new ApiException(messages.notFound());
            case HTTP_CONFLICT -> new ApiException(messages.conflict());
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
