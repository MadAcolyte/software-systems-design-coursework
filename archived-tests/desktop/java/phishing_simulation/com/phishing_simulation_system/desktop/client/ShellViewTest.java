package phishing_simulation.com.phishing_simulation_system.desktop.client;

import phishing_simulation.com.phishing_simulation_system.desktop.shell.MainForm;
import phishing_simulation.com.phishing_simulation_system.desktop.shell.ShellController;

import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import phishing_simulation.com.phishing_simulation_system.App;
import phishing_simulation.com.phishing_simulation_system.fxcontrollers.common.ViewLoader;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class ShellViewTest {
    private static void fx(Runnable action) throws Exception {
        var task = new FutureTask<Void>(() -> { action.run(); return null; });
        Platform.runLater(task);
        task.get(10, TimeUnit.SECONDS);
    }
    @Test void startupLoginRolesExpiryAndLogoutLoadWithoutPersistence() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        var client = new FakeDesktopClient();
        var session = new DesktopSession(() -> client, Platform::runLater);
        var root = new StackPane();
        Stage[] shellStage = {null};
        try {
            fx(() -> {
                try {
                    var app = new App();
                    var stage = new Stage();
                    app.start(stage);
                    assertTrue(stage.isShowing());
                    assertNotNull(stage.getScene().lookup("#organizationField"));
                    stage.close();
                    app.stop();
                    ViewLoader.show(root, "/mvp/shell.fxml", ShellController.class, () -> new ShellController(session));
                    shellStage[0] = new Stage();
                    shellStage[0].setScene(new javafx.scene.Scene(root, 1280, 800));
                    shellStage[0].show();
                    assertThrows(java.io.IOException.class, () -> ViewLoader.show(new StackPane(), "/mvp/shell.fxml", String.class, () -> "wrong"));
                    assertThrows(java.io.IOException.class, () -> ViewLoader.show(new StackPane(), "/mvp/missing.fxml"));
                    assertDoesNotThrow(() -> new phishing_simulation.com.phishing_simulation_system.desktop.simulationassignments.SimulationAssignmentsController(session).close());
                    assertDoesNotThrow(() -> new phishing_simulation.com.phishing_simulation_system.desktop.assignedsimulations.AssignedSimulationsController(session).close());
                    ((TextField) root.lookup("#organizationField")).setText(" a ");
                    ((TextField) root.lookup("#emailField")).setText(" manager@example.invalid ");
                    PasswordField password = (PasswordField) root.lookup("#passwordField");
                    password.setText("secret");
                    ((Button) root.lookup("#loginButton")).fire();
                    assertEquals("", password.getText());
                    assertEquals("a", client.organization);
                    assertEquals("manager@example.invalid", client.email);
                    assertEquals("secret", client.password);
                    assertTrue(root.lookup("#busy").isVisible());
                    assertTrue(root.lookup("#loginButton").isDisabled());
                } catch (Exception e) { throw new RuntimeException(e); }
            });
            // FX remains responsive while the login request is incomplete.
            fx(() -> assertNull(root.lookup("#identity")));
            client.login.complete(FakeDesktopClient.view("a", "CYBERSECURITY_MANAGER"));
            fx(() -> {
                root.applyCss(); root.layout();
                assertTrue(((Label) root.lookup("#identity")).getText().contains("Organization: a"));
                assertNull(root.lookup("#passwordField"));
                assertEquals(2, ((VBox) root.lookup("#navigation")).getChildren().size());
                assertNotNull(root.lookup("#simulationAssignmentsRoot"));
                ToggleButton menu = (ToggleButton) root.lookup("#menuToggle");
                menu.fire();
                assertFalse(root.lookup("#navigation").isVisible());
                assertFalse(root.lookup("#navigation").isManaged());
                menu.fire();
                assertTrue(root.lookup("#navigation").isVisible());
                ((Button) root.lookup("#logoutButton")).fire();
                assertNull(root.lookup("#identity"));
                assertNotNull(root.lookup("#organizationField"));
                assertEquals("", ((TextField) root.lookup("#emailField")).getText());
            });
            client.logout.complete(null);
            fx(() -> assertEquals("Logged out.", ((Label) root.lookup("#status")).getText()));
            for (String role : List.of("CYBERSECURITY_MANAGER", "CYBERSECURITY_ANALYST", "EMPLOYEE", "CYBERSECURITY_ENGINEER", "UNKNOWN")) {
                var api = new FakeDesktopClient();
                var scoped = new DesktopSession(() -> api, Platform::runLater);
                fx(() -> {
                    try { ViewLoader.show(root, "/mvp/shell.fxml", ShellController.class, () -> new ShellController(scoped)); }
                    catch (Exception e) { throw new RuntimeException(e); }
                    scoped.login("b", "b", "secret");
                });
                api.login.complete(FakeDesktopClient.view("b", role));
                fx(() -> {
                    root.applyCss(); root.layout();
                    VBox nav = (VBox) root.lookup("#navigation");
                    assertEquals(MainForm.permittedViews(role).size(), nav.getChildren().size());
                    nav.getChildren().forEach(button -> ((Button) button).fire());
                    if (MainForm.permittedViews(role).isEmpty()) {
                        Label unsupported = (Label) ((StackPane) root.lookup("#contentPane")).getChildren().getFirst();
                        assertTrue(unsupported.getText().contains("no supported MVP"));
                    }
                    scoped.execute(DesktopClient::currentSession, ignored -> fail());
                });
                api.current.completeExceptionally(new phishing_simulation.com.phishing_simulation_system.desktop.api.ApiException(
                        401, "SESSION_EXPIRED", "Expired", Map.of(), null));
                fx(() -> {
                    assertNull(root.lookup("#identity"));
                    assertNotNull(root.lookup("#loginButton"));
                    assertTrue(((Label) root.lookup("#status")).getText().contains("expired"));
                    scoped.close();
                });
                assertTrue(api.closed);
            }
            assertEquals(List.of(MainForm.View.CAMPAIGN_SETUP, MainForm.View.RESULTS), MainForm.permittedViews("CYBERSECURITY_MANAGER"));
            assertEquals(List.of(MainForm.View.EXECUTION, MainForm.View.RESULTS), MainForm.permittedViews("CYBERSECURITY_ANALYST"));
        } finally {
            fx(() -> { session.close(); if (shellStage[0]!=null) shellStage[0].close(); });
            Platform.exit();
        }
    }
}
