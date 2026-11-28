package com.dev.desktop.users;

import com.dev.desktop.api.ApiErrorMessages;
import com.dev.desktop.api.ApiHttpClient;
import com.dev.desktop.api.HttpMethod;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.auth.SessionApiClient;
import com.dev.desktop.auth.UserRole;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.dev.desktop.api.JsonFields.requireArray;

/** User administration by the engineer. Blocking; call outside the JavaFX application thread. */
public class UserApiClient {
    private static final String USERS_PATH = "/users";

    private static final ApiErrorMessages ERRORS = new ApiErrorMessages(
            "Check the fields and try again.",
            ApiErrorMessages.ACCESS_DENIED,
            ApiErrorMessages.NOT_FOUND,
            "This change conflicts with the current data. Refresh and try again.");

    private final SessionApiClient api;
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public UserApiClient() {
        this(new ApiHttpClient());
    }

    public UserApiClient(URI backendUri) {
        this(new ApiHttpClient(backendUri));
    }

    private UserApiClient(ApiHttpClient http) {
        api = new SessionApiClient(http, ERRORS);
    }

    public List<ManagedUser> users(LoginSession session) throws IOException, InterruptedException {
        List<ManagedUser> users = new ArrayList<>();
        for (JsonNode node : requireArray(api.request(session, USERS_PATH, HttpMethod.GET, null))) {
            users.add(mapper.treeToValue(node, ManagedUser.class));
        }
        return List.copyOf(users);
    }

    public ManagedUser createUser(LoginSession session, String name, String surname, String email,
                                  String password, UserRole role) throws IOException, InterruptedException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("surname", surname);
        body.put("email", email);
        body.put("password", password);
        body.put("role", role.name());
        return mapper.treeToValue(api.request(session, USERS_PATH, HttpMethod.POST, body), ManagedUser.class);
    }

    /** {@code role} may be null to keep the current role; {@code password} blank/null to keep the current one. */
    public ManagedUser updateUser(LoginSession session, long id, String name, String surname, String email,
                                  UserRole role, String password) throws IOException, InterruptedException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("surname", surname);
        body.put("email", email);
        if (role != null) {
            body.put("role", role.name());
        }
        if (password != null && !password.isBlank()) {
            body.put("password", password);
        }
        return mapper.treeToValue(api.request(session, USERS_PATH + "/" + id, HttpMethod.PUT, body), ManagedUser.class);
    }

    public void deleteUser(LoginSession session, long id) throws IOException, InterruptedException {
        api.request(session, USERS_PATH + "/" + id, HttpMethod.DELETE, null);
    }
}
