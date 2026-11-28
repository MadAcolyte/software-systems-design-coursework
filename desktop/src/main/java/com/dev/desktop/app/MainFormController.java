package com.dev.desktop.app;

import com.dev.desktop.auth.AuthApiClient;
import com.dev.desktop.auth.AuthenticatedUser;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.campaign.analyst.AnalystCampaignsController;
import com.dev.desktop.campaign.manager.ManagerCampaignsController;
import com.dev.desktop.campaign.results.CampaignResultsController;
import com.dev.desktop.campaign.results.EmployeeResultsController;
import com.dev.desktop.configuration.ConfigurationController;
import com.dev.desktop.templates.TemplateAdminController;
import com.dev.desktop.training.EmployeeTrainingController;
import com.dev.desktop.training.TrainingAssignmentController;
import com.dev.desktop.users.UserAdminController;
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
import java.util.function.Consumer;

/**
 * The main window: the signed-in user's header, a menu with the screens of their role, and the content area.
 * Each menu item loads its screen's FXML and hands the controller the session.
 */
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

    // ----- Menus of each role. The first menu item's screen opens at once and is kept for returning to. -----

    private void openManager(AuthenticatedUser profile) throws IOException {
        Parent campaigns = openScreen(ManagerCampaignsController.VIEW,
                (ManagerCampaignsController screen) -> screen.setSession(session, profile));
        addMenuItem("Simulation assignments", () -> showScreen(campaigns));
        addMenuItem("Results", () -> tryOpenScreen("Results", CampaignResultsController.VIEW,
                (CampaignResultsController screen) -> screen.setSession(session)));
    }

    private void openAnalyst(AuthenticatedUser profile) throws IOException {
        Parent campaigns = openScreen(AnalystCampaignsController.VIEW,
                (AnalystCampaignsController screen) -> screen.setSession(session, profile));
        addMenuItem("Assigned simulations", () -> showScreen(campaigns));
        addMenuItem("Assign trainings", () -> tryOpenScreen("Assign trainings", TrainingAssignmentController.VIEW,
                (TrainingAssignmentController screen) -> screen.setSession(session, profile)));
        addMenuItem("Results", () -> tryOpenScreen("Results", CampaignResultsController.VIEW,
                (CampaignResultsController screen) -> screen.setSession(session)));
    }

    private void openEmployee(AuthenticatedUser profile) throws IOException {
        Parent trainings = openScreen(EmployeeTrainingController.VIEW,
                (EmployeeTrainingController screen) -> screen.setSession(session, profile));
        addMenuItem("Trainings", () -> showScreen(trainings));
        addMenuItem("My results", () -> tryOpenScreen("My results", EmployeeResultsController.VIEW,
                (EmployeeResultsController screen) -> screen.setSession(session, profile)));
    }

    /** The engineer's screens reload every time, so each one shows the current server state. */
    private void openEngineer(AuthenticatedUser profile) {
        Runnable openUsers = () -> tryOpenScreen("Users", UserAdminController.VIEW,
                (UserAdminController screen) -> screen.setSession(session, profile));
        addMenuItem("Users", openUsers);
        addMenuItem("Phishing Templates", () -> tryOpenScreen("Phishing Templates", TemplateAdminController.VIEW,
                (TemplateAdminController screen) -> screen.setSession(session, profile)));
        addMenuItem("Configuration", () -> tryOpenScreen("Configuration", ConfigurationController.VIEW,
                (ConfigurationController screen) -> screen.setSession(session, profile)));
        openUsers.run();
    }

    // ----- Screens -----

    /** Loads the view, shows it, then passes the controller to {@code start}, which usually loads its data. */
    private <C> Parent openScreen(String view, Consumer<C> start) throws IOException {
        FXMLLoader loader = new FXMLLoader(MainFormController.class.getResource(view));
        Parent root = loader.load();
        showScreen(root);
        start.accept(loader.getController());
        return root;
    }

    private <C> void tryOpenScreen(String title, String view, Consumer<C> start) {
        try {
            openScreen(view, start);
        } catch (IOException exception) {
            showMessage("Could not open " + title + ". Please try again.");
        }
    }

    private void showScreen(Parent root) {
        contentPane.getChildren().setAll(root);
        // Keep navigation stable while the active screen is processing a request.
        navigation.disableProperty().bind(root.disableProperty());
    }

    private void showMessage(String text) {
        Label message = new Label(text);
        message.setWrapText(true);
        message.getStyleClass().add("welcome-text");
        contentPane.getChildren().setAll(message);
    }

    // ----- Menu -----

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

    // ----- Header and logout -----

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
}
