package phishing_simulation.com.phishing_simulation_system.desktop.auth;

import phishing_simulation.com.phishing_simulation_system.desktop.client.DesktopSession;

import javafx.fxml.FXML;
import javafx.scene.control.*;

public final class LoginForm {
    private final DesktopSession session;
    @FXML private TextField organizationField;
    @FXML private TextField emailField;
    @FXML private PasswordField passwordField;
    @FXML private Button loginButton;
    public LoginForm(DesktopSession session) { this.session = session; }
    @FXML private void login() {
        String password = passwordField.getText();
        passwordField.clear();
        session.login(organizationField.getText().trim(), emailField.getText().trim(), password);
    }
    public void setBusy(boolean busy) {
        loginButton.setDisable(busy);
        organizationField.setDisable(busy);
        emailField.setDisable(busy);
        passwordField.setDisable(busy);
    }
    public void clear() {
        if (organizationField != null) organizationField.clear();
        if (emailField != null) emailField.clear();
        if (passwordField != null) passwordField.clear();
    }
}
