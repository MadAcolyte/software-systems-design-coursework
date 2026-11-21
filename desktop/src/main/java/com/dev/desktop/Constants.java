package com.dev.desktop;

import java.time.Duration;

/** Shared desktop resources and backend API constants. */
public final class Constants {
    private Constants() {
    }

    public static final String API_URL_PROPERTY = "phishing.api.url";
    public static final String DEFAULT_API_URL = "http://localhost:8080";
    public static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    public static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);

    public static final int HTTP_OK = 200;
    public static final int HTTP_BAD_REQUEST = 400;
    public static final int HTTP_UNAUTHORIZED = 401;
    public static final String CONTENT_TYPE_HEADER = "Content-Type";
    public static final String ACCEPT_HEADER = "Accept";
    public static final String AUTHORIZATION_HEADER = "Authorization";
    public static final String APPLICATION_JSON = "application/json";
    public static final String BEARER_TOKEN_TYPE = "Bearer";

    public static final String JSON_EMAIL = "email";
    public static final String JSON_ID = "id";
    public static final String JSON_NAME = "name";
    public static final String JSON_SURNAME = "surname";
    public static final String JSON_ROLE = "role";

    public static final String SESSION_EXPIRED = "Your session has expired. Please sign in again.";

    public static final String SERVER_CONNECTION_FAILED = "Cannot connect to the server. Please try again.";
    public static final String MAIN_FORM_RESOURCE = "/mvp/main-form.fxml";
    public static final String MANAGER_FORM_RESOURCE = "/mvp/simulationAssignments-view.fxml";
    public static final String ANALYST_FORM_RESOURCE = "/mvp/assigned-simulations-view.fxml";
    public static final String RESULTS_RESOURCE = "/mvp/results-view.fxml";
    public static final String CAMPAIGN_EDITOR_RESOURCE = "/mvp/campaign-editor.fxml";
    public static final String CAMPAIGN_EDITOR_OPEN_FAILED = "Could not open the campaign form. Please try again.";
    public static final String MAIN_WINDOW_TITLE = "Phishing Simulation";
}
