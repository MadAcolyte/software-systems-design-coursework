package com.dev.desktop.auth;

import com.dev.desktop.api.ApiErrorMessages;
import com.dev.desktop.api.ApiHttpClient;
import com.dev.desktop.api.HttpMethod;
import com.dev.desktop.api.HttpStatus;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Map;

/** HTTP authentication against the backend; credentials and tokens are never persisted. */
public class AuthApiClient {
    private static final String LOGIN_PATH = "/auth/login";
    private static final String PROFILE_PATH = "/auth/me";
    private static final String LOGOUT_PATH = "/auth/logout";
    private static final String ACCESS_TOKEN_PATTERN = "[A-Za-z0-9_-]{43}";
    private static final String JSON_ID = "id";
    private static final String JSON_NAME = "name";
    private static final String JSON_SURNAME = "surname";
    private static final String JSON_EMAIL = "email";
    private static final String JSON_ROLE = "role";
    private static final String JSON_PASSWORD = "password";
    private static final String JSON_ACCESS_TOKEN = "accessToken";
    private static final String JSON_TOKEN_TYPE = "tokenType";
    private static final String JSON_EXPIRES_AT = "expiresAt";
    private static final String JSON_ORGANIZATION = "organization";
    private static final String INVALID_LOGIN_RESPONSE = "The server returned an invalid login response.";
    private static final String INVALID_LOGIN_FIELDS = "Check the email and password fields.";
    private static final String INVALID_CREDENTIALS = "Invalid email or password.";
    private static final String LOGIN_FAILED = "The server could not complete login. Please try again.";
    private static final String PROFILE_LOAD_FAILED = "Could not load your profile. Please try again.";
    private static final String INVALID_PROFILE_RESPONSE = "The server returned an invalid profile.";
    private static final String LOGOUT_FAILED = "The server could not end the session.";

    private final ApiHttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AuthApiClient() {
        httpClient = new ApiHttpClient();
    }

    public AuthApiClient(URI backendUri) {
        httpClient = new ApiHttpClient(backendUri);
    }

    /** Performs a blocking login; the caller must run this outside the JavaFX thread. */
    public LoginSession login(String email, String password) throws IOException, InterruptedException {
        Map<String, String> credentials = Map.of(JSON_EMAIL, email, JSON_PASSWORD, password);
        HttpResponse<String> response = httpClient.send(LOGIN_PATH, HttpMethod.POST, credentials);

        // Use known messages instead of displaying internal details from a server error body.
        return switch (response.statusCode()) {
            case HttpStatus.OK -> readSession(response.body());
            case HttpStatus.BAD_REQUEST -> throw new AuthenticationException(INVALID_LOGIN_FIELDS);
            case HttpStatus.UNAUTHORIZED -> throw new AuthenticationException(INVALID_CREDENTIALS);
            default -> throw new AuthenticationException(LOGIN_FAILED);
        };
    }

    /** Loads the verified identity; call outside the JavaFX thread. */
    public AuthenticatedUser me(LoginSession session) throws IOException, InterruptedException {
        HttpResponse<String> response = httpClient.sendAuthenticated(
                PROFILE_PATH, HttpMethod.GET, null, session.accessToken());

        return switch (response.statusCode()) {
            case HttpStatus.OK -> readProfile(response.body());
            case HttpStatus.UNAUTHORIZED -> throw new AuthenticationException(ApiErrorMessages.SESSION_EXPIRED);
            default -> throw new AuthenticationException(PROFILE_LOAD_FAILED);
        };
    }

    /** Revokes the token on the server; call outside the JavaFX thread. */
    public void logout(LoginSession session) throws IOException, InterruptedException {
        HttpResponse<String> response = httpClient.sendAuthenticated(
                LOGOUT_PATH, HttpMethod.POST, null, session.accessToken());

        // 401 means the token had already expired, which is the state logging out aims for.
        boolean sessionEnded = response.statusCode() == HttpStatus.NO_CONTENT
                || response.statusCode() == HttpStatus.UNAUTHORIZED;
        if (!sessionEnded) {
            throw new AuthenticationException(LOGOUT_FAILED);
        }
    }

    private LoginSession readSession(String responseBody) throws AuthenticationException {
        try {
            JsonNode body = objectMapper.readTree(responseBody);
            if (body == null) {
                throw new AuthenticationException(INVALID_LOGIN_RESPONSE);
            }

            String token = body.path(JSON_ACCESS_TOKEN).asText("");
            String tokenType = body.path(JSON_TOKEN_TYPE).asText("");
            Instant expiresAt = Instant.parse(body.path(JSON_EXPIRES_AT).asText(""));
            if (!token.matches(ACCESS_TOKEN_PATTERN)
                    || !tokenType.equals(ApiHttpClient.BEARER_TOKEN_TYPE)
                    || !expiresAt.isAfter(Instant.now())) {
                throw new AuthenticationException(INVALID_LOGIN_RESPONSE);
            }
            return new LoginSession(token, expiresAt);
        } catch (JsonProcessingException | DateTimeParseException exception) {
            throw new AuthenticationException(INVALID_LOGIN_RESPONSE);
        }
    }

    private AuthenticatedUser readProfile(String responseBody) throws AuthenticationException {
        try {
            JsonNode body = objectMapper.readTree(responseBody);
            if (body == null || !validId(body.path(JSON_ID))
                    || body.path(JSON_EMAIL).asText("").isBlank()) {
                throw new AuthenticationException(INVALID_PROFILE_RESPONSE);
            }
            JsonNode organization = body.path(JSON_ORGANIZATION);
            Long organizationId = null;
            if (!organization.isMissingNode() && !organization.isNull()) {
                JsonNode id = organization.path(JSON_ID);
                if (!validId(id)) {
                    throw new AuthenticationException(INVALID_PROFILE_RESPONSE);
                }
                organizationId = id.longValue();
            }
            return new AuthenticatedUser(
                    body.path(JSON_ID).asLong(),
                    body.path(JSON_NAME).asText(""),
                    body.path(JSON_SURNAME).asText(""),
                    body.path(JSON_EMAIL).asText(),
                    UserRole.valueOf(body.path(JSON_ROLE).asText("")),
                    organizationId);
        } catch (JsonProcessingException | IllegalArgumentException exception) {
            throw new AuthenticationException(INVALID_PROFILE_RESPONSE);
        }
    }

    private boolean validId(JsonNode value) {
        return value.isIntegralNumber() && value.canConvertToLong();
    }
}
