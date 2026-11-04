package phishing_simulation.com.phishing_simulation_system.desktop.shell;

import phishing_simulation.com.phishing_simulation_system.desktop.client.DesktopClient;
import phishing_simulation.com.phishing_simulation_system.desktop.client.DesktopSession;
import phishing_simulation.com.phishing_simulation_system.desktop.simulationassignments.SimulationAssignmentsController;

import phishing_simulation.com.phishing_simulation_system.desktop.assignedsimulations.AssignedSimulationsController;
import phishing_simulation.com.phishing_simulation_system.desktop.results.ResultsController;

import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import phishing_simulation.com.phishing_simulation_system.desktop.api.SessionDto;
import java.util.List;
import phishing_simulation.com.phishing_simulation_system.fxcontrollers.common.ViewLoader;
import java.io.IOException;

public final class MainForm {
    public enum View { CAMPAIGN_SETUP, EXECUTION, RESULTS }
    private final DesktopSession session;
    private final SessionDto.User user;
    @FXML private Label identity;
    @FXML private VBox navigation;
    @FXML private StackPane contentPane;
    private AutoCloseable activeScreen;
    public MainForm(DesktopSession session, SessionDto.User user) { this.session = session; this.user = user; }
    public static List<View> permittedViews(String role) {
        return switch (role) {
            case "CYBERSECURITY_MANAGER" -> List.of(View.CAMPAIGN_SETUP, View.RESULTS);
            case "CYBERSECURITY_ANALYST" -> List.of(View.EXECUTION, View.RESULTS);
            default -> List.of();
        };
    }
    @FXML private void initialize() {
        identity.setText("Welcome, " + user.fullName() + " | Organization: " + user.organizationCode());
        for (View view : permittedViews(user.role())) {
            Button button = new Button(switch (view) {
                case CAMPAIGN_SETUP -> "Simulation Assignments";
                case EXECUTION -> "Assigned Campaigns";
                case RESULTS -> "CYBERSECURITY_MANAGER".equals(user.role()) ? "Results and Statistics" : "Simulation Results";
            });
            button.setId("navigation" + view.name());
            button.setUserData(view);
            button.setPrefWidth(186);
            button.setMaxWidth(Double.MAX_VALUE);
            button.setOnAction(event -> show(view));
            navigation.getChildren().add(button);
        }
        if (permittedViews(user.role()).isEmpty()) {
            contentPane.getChildren().setAll(new Label("This role has no supported MVP desktop view. Please log out and use a manager or analyst account."));
        } else show(permittedViews(user.role()).getFirst());
    }
    public void show(View view) {
        if (!permittedViews(user.role()).contains(view)) throw new IllegalArgumentException("View is not permitted for this role");
        navigation.getChildren().forEach(button -> button.setStyle(button.getUserData() == view
                ? "-fx-background-color: #dbeafe; -fx-text-fill: #1d4ed8; -fx-font-weight: bold;" : ""));
        closeActiveScreen();
        switch (view) {
            case RESULTS -> load("/mvp/results-view.fxml", ResultsController.class, new ResultsController(session));
            case EXECUTION -> load("/mvp/assignedSimulations-view.fxml", AssignedSimulationsController.class,
                    new AssignedSimulationsController(session));
            case CAMPAIGN_SETUP -> load("/mvp/simulationAssignments-view.fxml", SimulationAssignmentsController.class,
                    new SimulationAssignmentsController(session));
        }
    }

    private <T extends AutoCloseable> void load(String resource, Class<T> type, T controller) {
        activeScreen = controller;
        try {
            ViewLoader.show(contentPane, resource, type, () -> controller);
        } catch (IOException | RuntimeException error) {
            phishing_simulation.com.phishing_simulation_system.desktop.common.ScreenLifecycle.loadFailed(resource, error);
            closeActiveScreen();
            contentPane.getChildren().setAll(new Label("The screen could not be loaded. Please reopen it."));
        }
    }

    private void closeActiveScreen() {
        AutoCloseable previous = activeScreen;
        activeScreen = null;
        phishing_simulation.com.phishing_simulation_system.desktop.common.ScreenLifecycle.dispose(previous);
    }

    @FXML private void logout() { session.logout(); }
    @FXML private void refreshSession() { session.execute(DesktopClient::currentSession, ignored -> {}); }
    public void clear() {
        closeActiveScreen();
        if (identity != null) identity.setText("");
        if (navigation != null) navigation.getChildren().clear();
        if (contentPane != null) contentPane.getChildren().clear();
    }
}
