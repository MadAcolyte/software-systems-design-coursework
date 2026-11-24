package com.dev.desktop;

import com.dev.desktop.analyst.AnalystController;
import com.dev.desktop.analyst.TrainingAssignmentController;
import com.dev.desktop.auth.AuthenticatedUser;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.engineer.EngineerConfigController;
import com.dev.desktop.engineer.TemplateAdminController;
import com.dev.desktop.employee.EmployeeTrainingController;
import com.dev.desktop.engineer.UserAdminController;
import com.dev.desktop.manager.ManagerController;
import com.dev.desktop.manager.ManagerResultsController;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.util.Objects;

public class MainFormController {
    @FXML private Label identity;
    @FXML private VBox navigation;
    @FXML private StackPane contentPane;

    private LoginSession session;

    /** Uses the backend identity for display; API authorization remains on the backend. */
    public void setSession(LoginSession session, AuthenticatedUser profile) throws IOException {
        this.session = Objects.requireNonNull(session);
        Objects.requireNonNull(profile);
        identity.setText((profile.name() + " " + profile.surname()).trim()
                + " | " + profile.email() + " | " + profile.role().name().replace('_', ' '));
        navigation.getChildren().clear();
        switch (profile.role()) {
            case CYBERSECURITY_MANAGER -> openManager(profile);
            case CYBERSECURITY_ANALYST -> openAnalyst(profile);
            case CYBERSECURITY_ENGINEER -> openEngineer(profile);
            case EMPLOYEE -> openEmployee(profile);
        }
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

    /** The employee's single screen: the trainings assigned to them. */
    private void openEmployee(AuthenticatedUser profile) throws IOException {
        FXMLLoader loader = new FXMLLoader(getClass().getResource(Constants.EMPLOYEE_TRAININGS_RESOURCE));
        Parent root = loader.load();
        EmployeeTrainingController controller = loader.getController();
        showScreen(root);
        addMenuItem("Trainings", () -> showScreen(root));
        controller.setSession(session, profile);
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
        button.setMaxWidth(Double.MAX_VALUE);
        button.setOnAction(event -> action.run());
        navigation.getChildren().add(button);
    }

    private void showMessage(String text) {
        Label message = new Label(text);
        message.setWrapText(true);
        message.setStyle("-fx-padding: 24; -fx-font-size: 20;");
        contentPane.getChildren().setAll(message);
    }
}
