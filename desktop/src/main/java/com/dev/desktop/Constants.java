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
    public static final int HTTP_NO_CONTENT = 204;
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
    public static final String LOGIN_FORM_RESOURCE = "/view/auth/login-form.fxml";
    public static final String MAIN_FORM_RESOURCE = "/view/shared/main-form.fxml";
    public static final String MANAGER_FORM_RESOURCE = "/view/manager/simulationAssignments-view.fxml";
    public static final String ANALYST_FORM_RESOURCE = "/view/analyst/assigned-simulations-view.fxml";
    public static final String RESULTS_RESOURCE = "/view/shared/results-view.fxml";
    public static final String CAMPAIGN_EDITOR_RESOURCE = "/view/manager/campaign-editor.fxml";
    public static final String CAMPAIGN_EDITOR_OPEN_FAILED = "Could not open the campaign form. Please try again.";
    public static final String ENGINEER_USERS_RESOURCE = "/view/engineer/users-view.fxml";
    public static final String ENGINEER_TEMPLATES_RESOURCE = "/view/engineer/templates-view.fxml";
    public static final String ENGINEER_CONFIG_RESOURCE = "/view/engineer/config-view.fxml";
    public static final String ENGINEER_USER_EDITOR_RESOURCE = "/view/engineer/user-editor.fxml";
    public static final String ENGINEER_TEMPLATE_EDITOR_RESOURCE = "/view/engineer/template-editor.fxml";
    public static final String ENGINEER_EDITOR_OPEN_FAILED = "Could not open the form. Please try again.";
    public static final String EMPLOYEE_TRAININGS_RESOURCE = "/view/employee/trainings-view.fxml";
    public static final String EMPLOYEE_RESULTS_RESOURCE = "/view/employee/results-view.fxml";
    public static final String ANALYST_TRAININGS_RESOURCE = "/view/analyst/trainings-view.fxml";
    public static final String TRAINING_EDITOR_RESOURCE = "/view/analyst/training-editor.fxml";
    public static final String MAIN_WINDOW_TITLE = "Phishing Simulation";
    public static final String STYLESHEET_RESOURCE = "/style/app.css";
}
