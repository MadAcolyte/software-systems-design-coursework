package com.dev.desktop;

import com.dev.desktop.auth.AuthenticatedUser;
import com.dev.desktop.auth.LoginSession;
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
            case CYBERSECURITY_ANALYST -> {
                addPendingScreen("Assigned simulations");
                addPendingScreen("Results");
            }
            case CYBERSECURITY_ENGINEER, EMPLOYEE -> { }
        }
    }

    private void openManager(AuthenticatedUser profile) throws IOException {
        FXMLLoader loader = new FXMLLoader(getClass().getResource(Constants.MANAGER_FORM_RESOURCE));
        Parent root = loader.load();
        ManagerController controller = loader.getController();
        showManagerScreen(root);
        addMenuItem("Simulation assignments", () -> showManagerScreen(root));
        addMenuItem("Results", this::openManagerResults);
        controller.setSession(session, profile);
    }

    private void openManagerResults() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource(Constants.MANAGER_RESULTS_RESOURCE));
            Parent root = loader.load();
            ManagerResultsController controller = loader.getController();
            showManagerScreen(root);
            controller.setSession(session);
        } catch (IOException exception) {
            showMessage("Could not open Results. Please try again.");
        }
    }

    private void showManagerScreen(Parent root) {
        contentPane.getChildren().setAll(root);
        // Keep navigation stable while the active screen is processing a request.
        navigation.disableProperty().bind(root.disableProperty());
    }

    private void addPendingScreen(String title) {
        addMenuItem(title, () -> showMessage(title + "\nThis screen is not connected yet."));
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

    public LoginSession getSession() {
        return session;
    }
}
