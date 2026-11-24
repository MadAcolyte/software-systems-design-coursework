package com.dev.desktop;

import com.dev.desktop.analyst.AnalystController;
import com.dev.desktop.analyst.TrainingAssignmentController;
import com.dev.desktop.auth.AuthApiClient;
import com.dev.desktop.auth.AuthenticatedUser;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.engineer.EngineerConfigController;
import com.dev.desktop.engineer.TemplateAdminController;
import com.dev.desktop.employee.EmployeeResultsController;
import com.dev.desktop.employee.EmployeeTrainingController;
import com.dev.desktop.engineer.UserAdminController;
import com.dev.desktop.manager.ManagerController;
import com.dev.desktop.manager.ManagerResultsController;
import javafx.css.PseudoClass;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.io.IOException;
import java.util.Locale;
import java.util.Objects;

public class MainFormController {
    private static final System.Logger LOG = System.getLogger(MainFormController.class.getName());
    private static final PseudoClass ACTIVE_MENU_ITEM = PseudoClass.getPseudoClass("active");
    private static final String LOGOUT_THREAD_NAME = "logout";

    @FXML private Label userInitials;
    @FXML private Label userName;
    @FXML private Label userEmail;
    @FXML private Label roleBadge;
    @FXML private VBox navigation;
    @FXML private StackPane contentPane;

    private LoginSession session;

    /** Uses the backend identity for display; API authorization remains on the backend. */
    public void setSession(LoginSession session, AuthenticatedUser profile) throws IOException {
        this.session = Objects.requireNonNull(session);
        Objects.requireNonNull(profile);
        showIdentity(profile);
        navigation.getChildren().clear();
        switch (profile.role()) {
            case CYBERSECURITY_MANAGER -> openManager(profile);
            case CYBERSECURITY_ANALYST -> openAnalyst(profile);
            case CYBERSECURITY_ENGINEER -> openEngineer(profile);
            case EMPLOYEE -> openEmployee(profile);
        }
    }

    /** Returns to the login screen at once; the token is revoked on the server in the background. */
    @FXML
    private void logout() {
        revokeInBackground(session);
        try {
            LoginScreen.open((Stage) contentPane.getScene().getWindow());
        } catch (IOException exception) {
            showMessage("Could not open the login screen. Please restart the application.");
        }
    }

    private static void revokeInBackground(LoginSession endedSession) {
        Thread worker = new Thread(() -> {
            try {
                new AuthApiClient().logout(endedSession);
            } catch (IOException exception) {
                // Not shown to the user: they are already logged out of the app, and the
                // token stops working on its own when it expires.
                LOG.log(System.Logger.Level.WARNING, "Could not revoke the session token", exception);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        }, LOGOUT_THREAD_NAME);
        worker.setDaemon(true);
        worker.start();
    }

    private void showIdentity(AuthenticatedUser profile) {
        String fullName = (profile.name() + " " + profile.surname()).trim();
        userName.setText(fullName.isEmpty() ? profile.email() : fullName);
        userEmail.setText(profile.email());
        userInitials.setText(initials(profile));
        roleBadge.setText(profile.role().displayName().toUpperCase(Locale.ROOT));
    }

    /** "Anna Nowak" becomes "AN"; without a name, the first letter of the email is used. */
    private static String initials(AuthenticatedUser profile) {
        StringBuilder initials = new StringBuilder();
        for (String part : new String[] {profile.name(), profile.surname()}) {
            if (part != null && !part.isBlank()) {
                initials.append(part.strip().charAt(0));
            }
        }
        if (initials.isEmpty() && !profile.email().isEmpty()) {
            initials.append(profile.email().charAt(0));
        }
        return initials.toString().toUpperCase(Locale.ROOT);
    }

    private void openManager(AuthenticatedUser profile) throws IOException {
        FXMLLoader loader = new FXMLLoader(getClass().getResource(Constants.MANAGER_FORM_RESOURCE));
        Parent root = loader.load();
        ManagerController controller = loader.getController();
        showScreen(root);
        addMenuItem("Simulation assignments", () -> showScreen(root));
        addMenuItem("Results", this::openResults);
        controller.setSession(session, profile);
    }

    private void openAnalyst(AuthenticatedUser profile) throws IOException {
        FXMLLoader loader = new FXMLLoader(getClass().getResource(Constants.ANALYST_FORM_RESOURCE));
        Parent root = loader.load();
        AnalystController controller = loader.getController();
        showScreen(root);
        addMenuItem("Assigned simulations", () -> showScreen(root));
        addMenuItem("Assign trainings", () -> openAnalystTrainings(profile));
        addMenuItem("Results", this::openResults);
        controller.setSession(session, profile);
    }

    /** The analyst creates trainings and assigns them to employees in their organization. */
    private void openAnalystTrainings(AuthenticatedUser profile) {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource(Constants.ANALYST_TRAININGS_RESOURCE));
            Parent root = loader.load();
            TrainingAssignmentController controller = loader.getController();
            showScreen(root);
            controller.setSession(session, profile);
        } catch (IOException exception) {
            showMessage("Could not open Assign trainings. Please try again.");
        }
    }

    /** The employee sees the trainings assigned to them and their own simulation results. */
    private void openEmployee(AuthenticatedUser profile) throws IOException {
        FXMLLoader loader = new FXMLLoader(getClass().getResource(Constants.EMPLOYEE_TRAININGS_RESOURCE));
        Parent root = loader.load();
        EmployeeTrainingController controller = loader.getController();
        showScreen(root);
        addMenuItem("Trainings", () -> showScreen(root));
        addMenuItem("My results", () -> openEmployeeResults(profile));
        controller.setSession(session, profile);
    }

    private void openEmployeeResults(AuthenticatedUser profile) {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource(Constants.EMPLOYEE_RESULTS_RESOURCE));
            Parent root = loader.load();
            EmployeeResultsController controller = loader.getController();
            showScreen(root);
            controller.setSession(session, profile);
        } catch (IOException exception) {
            showMessage("Could not open My results. Please try again.");
        }
    }

    /** The engineer administers users, phishing templates and the Gmail/Gemini configuration. */
    private void openEngineer(AuthenticatedUser profile) {
        addMenuItem("Users", () -> openEngineerScreen(Constants.ENGINEER_USERS_RESOURCE, profile));
        addMenuItem("Phishing Templates", () -> openEngineerScreen(Constants.ENGINEER_TEMPLATES_RESOURCE, profile));
        addMenuItem("Configuration", () -> openEngineerScreen(Constants.ENGINEER_CONFIG_RESOURCE, profile));
        openEngineerScreen(Constants.ENGINEER_USERS_RESOURCE, profile);
    }

    private void openEngineerScreen(String resource, AuthenticatedUser profile) {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource(resource));
            Parent root = loader.load();
            Object controller = loader.getController();
            showScreen(root);
            if (controller instanceof UserAdminController users) {
                users.setSession(session, profile);
            } else if (controller instanceof TemplateAdminController templates) {
                templates.setSession(session, profile);
            } else if (controller instanceof EngineerConfigController config) {
                config.setSession(session, profile);
            }
        } catch (IOException exception) {
            showMessage("Could not open this screen. Please try again.");
        }
    }

    /** Managers and analysts share this screen; the backend lists only the campaigns each may see. */
    private void openResults() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource(Constants.RESULTS_RESOURCE));
            Parent root = loader.load();
            ManagerResultsController controller = loader.getController();
            showScreen(root);
            controller.setSession(session);
        } catch (IOException exception) {
            showMessage("Could not open Results. Please try again.");
        }
    }

    private void showScreen(Parent root) {
        contentPane.getChildren().setAll(root);
        // Keep navigation stable while the active screen is processing a request.
        navigation.disableProperty().bind(root.disableProperty());
    }

    private void addMenuItem(String title, Runnable action) {
        Button button = new Button(title);
        button.getStyleClass().add("nav-button");
        button.setMaxWidth(Double.MAX_VALUE);
        button.setOnAction(event -> {
            markActive(button);
            action.run();
        });
        navigation.getChildren().add(button);

        // Every role opens the screen behind its first menu item.
        boolean isFirstItem = navigation.getChildren().size() == 1;
        if (isFirstItem) {
            markActive(button);
        }
    }

    private void markActive(Button activeButton) {
        for (Node item : navigation.getChildren()) {
            item.pseudoClassStateChanged(ACTIVE_MENU_ITEM, item == activeButton);
        }
    }

    private void showMessage(String text) {
        Label message = new Label(text);
        message.setWrapText(true);
        message.getStyleClass().add("welcome-text");
        contentPane.getChildren().setAll(message);
    }
}
