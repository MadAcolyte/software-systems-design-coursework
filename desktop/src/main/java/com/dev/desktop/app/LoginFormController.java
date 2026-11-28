package com.dev.desktop.app;

import com.dev.desktop.auth.AuthApiClient;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.common.BackgroundTask;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.stage.Stage;

import java.io.IOException;

public class LoginFormController {
    public static final String VIEW = "/view/app/login-form.fxml";
    private static final int MAX_EMAIL_LENGTH = 254;
    private static final int MAX_PASSWORD_LENGTH = 1024;
    private static final String LOGIN_FIELDS_REQUIRED = "Enter an email and password.";
    private static final String LOGIN_IN_PROGRESS = "Signing in...";
    private static final String MAIN_FORM_OPEN_FAILED = "Signed in, but the main screen could not be opened. Please try again.";
    private static final String LOGIN_THREAD_NAME = "login";

    @FXML
    private TextField emailField;
    @FXML
    private PasswordField passwordField;
    @FXML
    private Button loginButton;
    @FXML
    private Label messageLabel;

    private final AuthApiClient authClient = new AuthApiClient();
    private final MainFormNavigator navigator;
    private LoginSession session;

    public LoginFormController() {
        this(new MainFormNavigator());
    }

    public LoginFormController(MainFormNavigator navigator) {
        this.navigator = navigator;
    }

    @FXML
    private void login() {
        if (loginButton.isDisable() || session != null) {
            return;
        }

        String email = emailField.getText().trim();
        String password = passwordField.getText();
        if (email.isEmpty() || email.length() > MAX_EMAIL_LENGTH
                || password.isEmpty() || password.length() > MAX_PASSWORD_LENGTH) {
            messageLabel.setText(LOGIN_FIELDS_REQUIRED);
            return;
        }

        passwordField.clear();
        setFormDisabled(true);
        messageLabel.setText(LOGIN_IN_PROGRESS);

        LoginTask task = new LoginTask(authClient, email, password);
        BackgroundTask.run(LOGIN_THREAD_NAME, task, this::completeLogin, this::showLoginFailure);
    }

    private void completeLogin(LoginTask.Result result) {
        try {
            Stage stage = (Stage) loginButton.getScene().getWindow();
            navigator.open(stage, result.session(), result.profile());
            session = result.session();
        } catch (IOException exception) {
            setFormDisabled(false);
            messageLabel.setText(MAIN_FORM_OPEN_FAILED);
        }
    }

    private void showLoginFailure(String message) {
        setFormDisabled(false);
        messageLabel.setText(message);
    }

    private void setFormDisabled(boolean disabled) {
        emailField.setDisable(disabled);
        passwordField.setDisable(disabled);
        loginButton.setDisable(disabled);
    }
}
