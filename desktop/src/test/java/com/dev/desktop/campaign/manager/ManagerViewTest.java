package com.dev.desktop.campaign.manager;

import com.dev.desktop.JavaFxToolkit;
import com.dev.desktop.api.ApiHttpClient;
import com.dev.desktop.api.LoopbackServer;
import com.dev.desktop.app.LoginFormController;
import com.dev.desktop.app.MainFormNavigator;
import com.dev.desktop.auth.AuthenticatedUser;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.campaign.Campaign;
import com.dev.desktop.campaign.CampaignFixtures;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.PieChart;
import javafx.scene.control.*;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.*;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the real login task, FXML wiring and manager HTTP requests with a local server. */
class ManagerViewTest {
    private HttpServer server;
    private Stage stage;
    private String previousUrl;
    private final ObjectMapper mapper = new ObjectMapper();
    private final List<JsonNode> campaigns = new ArrayList<>();
    private volatile int saveStatus = 200;
    private volatile int saveRequests;
    private volatile int logoutRequests;

    @BeforeAll
    static void startJavaFx() throws Exception {
        JavaFxToolkit.start();
    }

    @BeforeEach
    void startServerAndLoginForm() throws Exception {
        previousUrl = System.getProperty(ApiHttpClient.API_URL_PROPERTY);
        campaigns.add(mapper.readTree(CampaignFixtures.CAMPAIGN));
        server = LoopbackServer.start(exchange -> {
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            String response;
            int status = 200;
            if (path.equals("/auth/login") && method.equals("POST")) {
                response = mapper.writeValueAsString(java.util.Map.of("accessToken", "a".repeat(43),
                        "tokenType", "Bearer", "expiresAt", Instant.now().plusSeconds(300).toString()));
            } else if (!("Bearer " + "a".repeat(43)).equals(
                    exchange.getRequestHeaders().getFirst("Authorization"))) {
                status = 401;
                response = "{}";
            } else if (path.equals("/auth/logout") && method.equals("POST")) {
                logoutRequests++;
                status = 204;
                response = "";
            } else if (path.equals("/auth/me") && method.equals("GET")) {
                response = """
                        {"id":1,"name":"Manager","surname":"Test","email":"manager@example.com",
                         "role":"CYBERSECURITY_MANAGER","organization":{"id":8}}
                        """;
            } else if (path.equals("/templates") && method.equals("GET")) {
                response = "[{\"id\":2,\"name\":\"Invoice\"}]";
            } else if (path.equals("/users/directory") && method.equals("GET")) {
                response = """
                        [{"id":3,"name":"Anna","surname":"Nowak","email":"anna@example.com",
                          "role":"CYBERSECURITY_ANALYST","organization":{"id":8}},
                         {"id":4,"name":"Jan","surname":"Test","email":"jan@example.com",
                          "role":"EMPLOYEE"}]
                        """;
            } else if (path.equals("/campaigns") && method.equals("GET")) {
                response = mapper.writeValueAsString(campaigns);
            } else if ((method.equals("POST") && path.equals("/campaigns"))
                    || (method.equals("PUT") && path.equals("/campaigns/7"))) {
                saveRequests++;
                status = saveStatus;
                if (status == 200) {
                    JsonNode input = mapper.readTree(exchange.getRequestBody());
                    ObjectNode saved = (ObjectNode) mapper.readTree(CampaignFixtures.CAMPAIGN);
                    saved.put("id", method.equals("POST") ? 8 : 7);
                    saved.put("name", input.get("name").asText());
                    if (method.equals("PUT")) {
                        campaigns.removeIf(campaign -> campaign.get("id").asLong() == 7);
                    }
                    campaigns.add(saved);
                    response = saved.toString();
                } else {
                    response = "private conflict details";
                }
            } else if (method.equals("GET") && path.matches("/campaigns/[0-9]+/summary")) {
                response = CampaignFixtures.SUMMARY;
            } else {
                status = 404;
                response = "{}";
            }
            LoopbackServer.respond(exchange, status, response);
        });
        System.setProperty(ApiHttpClient.API_URL_PROPERTY, LoopbackServer.uri(server).toString());
        fx(() -> {
            stage = new Stage();
            Parent login = FXMLLoader.load(getClass().getResource(LoginFormController.VIEW));
            stage.setScene(new Scene(login));
            stage.show();
            ((TextField) login.lookup("#emailField")).setText("manager@example.com");
            ((PasswordField) login.lookup("#passwordField")).setText("secret");
            ((Button) login.lookup("#loginButton")).fire();
            return null;
        });
        await(() -> stage.getTitle() != null && stage.getTitle().endsWith(" - Manager")
                && stage.getScene().lookup("#simulationAssignmentsRoot") != null
                && !stage.getScene().lookup("#simulationAssignmentsRoot").isDisable());
    }

    @AfterEach
    void stopServerAndWindow() throws Exception {
        if (stage != null) {
            fx(() -> {
                for (Window window : List.copyOf(Window.getWindows())) {
                    window.hide();
                }
                stage.close();
                return null;
            });
        }
        server.stop(0);
        if (previousUrl == null) {
            System.clearProperty(ApiHttpClient.API_URL_PROPERTY);
        } else {
            System.setProperty(ApiHttpClient.API_URL_PROPERTY, previousUrl);
        }
    }

    @Test
    void navigationFailureReenablesLoginAndSuppressesDoubleSubmit() throws Exception {
        var attempts = new AtomicInteger();
        MainFormNavigator unavailable = new MainFormNavigator() {
            @Override
            public void open(Stage window, LoginSession session, AuthenticatedUser profile) throws IOException {
                attempts.incrementAndGet();
                throw new IOException("Test navigation failure");
            }
        };
        fx(() -> {
            FXMLLoader loader = new FXMLLoader(getClass().getResource(LoginFormController.VIEW));
            loader.setControllerFactory(type -> new LoginFormController(unavailable));
            stage.setScene(new Scene(loader.load()));
            ((TextField) node("emailField")).setText("manager@example.com");
            ((PasswordField) node("passwordField")).setText("secret");
            Button login = (Button) node("loginButton");
            login.fire();
            login.fire();
            assertTrue(login.isDisable());
            assertTrue(((PasswordField) node("passwordField")).getText().isEmpty());
            return null;
        });
        await(() -> !node("loginButton").isDisable());
        fx(() -> {
            assertEquals(1, attempts.get());
            assertFalse(node("emailField").isDisable());
            assertFalse(node("passwordField").isDisable());
            assertTrue(((Label) node("messageLabel")).getText().contains("main screen could not be opened"));
            return null;
        });
    }

    @Test
    void managerLoginOpensAssignmentsAndSupportsCreatingEditingAndFiltering() throws Exception {
        fx(() -> {
            assertTrue(((Label) node("userEmail")).getText().contains("manager@example.com"));
            assertEquals(1, table().getItems().size());
            assertNull(stage.getScene().lookup("#editorRoot"));
            button("New assignment").fire();
            assertNotNull(editorWindow());
            Stage modal = (Stage) editorWindow();
            assertEquals(stage, modal.getOwner());
            assertEquals(Modality.WINDOW_MODAL, modal.getModality());
            assertEquals(1, ((ComboBox<?>) node("analystField")).getItems().size());
            assertEquals(1, ((ListView<?>) node("availableEmployees")).getItems().size());
            ((TextField) node("nameField")).setText("New awareness");
            ((ComboBox<?>) node("templateField")).getSelectionModel().selectFirst();
            ((ComboBox<?>) node("analystField")).getSelectionModel().selectFirst();
            ((ListView<?>) node("availableEmployees")).getSelectionModel().selectFirst();
            button("Add >").fire();
            assertEquals(1, ((ListView<?>) node("selectedEmployees")).getItems().size());
            button("Save assignment").fire();
            return null;
        });
        await(() -> editorWindow() == null && !node("simulationAssignmentsRoot").isDisable());
        fx(() -> {
            assertEquals(2, table().getItems().size());
            assertEquals("Campaign saved.", ((Label) node("message")).getText());
            ((TextField) node("campaignSearch")).setText("Awareness");
            assertEquals(2, table().getItems().size());
            ((TextField) node("campaignSearch")).setText("Invoice");
            assertEquals(2, table().getItems().size());
            ((TextField) node("campaignSearch")).setText("missing");
            assertEquals(0, table().getItems().size());
            ((TextField) node("campaignSearch")).clear();
            table().getSelectionModel().selectFirst();
            button("Edit draft").fire();
            ((TextField) node("nameField")).setText("Updated awareness");
            button("Save assignment").fire();
            return null;
        });
        await(() -> editorWindow() == null && !node("simulationAssignmentsRoot").isDisable());
        fx(() -> {
            assertEquals(2, table().getItems().size());
            assertTrue(table().getItems().stream().anyMatch(campaign -> campaign.name().equals("Updated awareness")));
            return null;
        });
    }

    @Test
    void resultsMenuLoadsResultsFxmlAndLetsManagerReturnToAssignments() throws Exception {
        fx(() -> {
            ((TextField) node("campaignSearch")).setText("Awareness");
            button("Results").fire();
            assertNotNull(node("resultsStatisticsRoot"));
            assertNull(node("simulationAssignmentsRoot"));
            return null;
        });
        await(() -> !node("resultsStatisticsRoot").isDisable());
        fx(() -> {
            assertEquals("Results and Statistics", ((Label) node("pageTitleLabel")).getText());
            ComboBox<?> campaignFilter = (ComboBox<?>) node("campaignFilterComboBox");
            assertEquals(1, campaignFilter.getItems().size());
            campaignFilter.getSelectionModel().selectFirst();
            assertEquals("-", ((Label) node("targetedValueLabel")).getText());
            String details = ((Label) node("summaryLabel")).getText();
            assertTrue(details.contains("Status: DRAFT"));
            assertTrue(details.contains("Template: Invoice"));
            return null;
        });
        await(() -> ((Label) node("targetedValueLabel")).getText().equals("2"));
        fx(() -> {
            assertEquals("0", ((Label) node("successfulValueLabel")).getText());
            assertEquals("1", ((Label) node("failedValueLabel")).getText());
            assertEquals("1", ((Label) node("noResponseValueLabel")).getText());
            assertEquals(3, ((PieChart) node("outcomePieChart")).getData().size());
            assertEquals(5, ((BarChart<?, ?>) node("activityBarChart")).getData().getFirst().getData().size());
            TableView<?> participants = (TableView<?>) node("participantsTable");
            assertEquals(2, participants.getItems().size());
            assertNull(node("analystDetailsScrollPane"));

            button("Simulation assignments").fire();
            assertNull(node("resultsStatisticsRoot"));
            assertNotNull(node("simulationAssignmentsRoot"));
            assertEquals("Awareness", ((TextField) node("campaignSearch")).getText());
            assertTrue(button("New assignment").isVisible());
            return null;
        });
    }

    @Test
    void logoutRevokesTheTokenAndReturnsToTheLoginForm() throws Exception {
        fx(() -> {
            button("Log out").fire();
            return null;
        });
        await(() -> stage.getTitle().endsWith(" - Login") && stage.getScene().lookup("#loginButton") != null);
        await(() -> logoutRequests == 1);
    }

    @Test
    void refreshPreservesSelectionAndUpdatesLifecycleActionsAndFilters() throws Exception {
        fx(() -> {
            table().getSelectionModel().selectFirst();
            assertFalse(button("Edit draft").isDisable());
            assertFalse(button("Delete").isDisable());
            campaigns.set(0, mapper.readTree(CampaignFixtures.CAMPAIGN.replace("DRAFT", "ACTIVE")));
            button("Refresh").fire();
            return null;
        });
        await(() -> !node("simulationAssignmentsRoot").isDisable());
        fx(() -> {
            assertEquals(7, table().getSelectionModel().getSelectedItem().id());
            assertTrue(button("Edit draft").isDisable());
            assertTrue(button("Delete").isDisable());

            @SuppressWarnings("unchecked")
            ComboBox<String> statuses = (ComboBox<String>) node("statusFilter");
            statuses.setValue("DRAFT");
            assertTrue(table().getItems().isEmpty());
            assertEquals("0 of 1 campaigns", ((Label) node("campaignCount")).getText());
            statuses.setValue("ACTIVE");
            assertEquals(1, table().getItems().size());
            ((TextField) node("campaignSearch")).setText("ANNA");
            assertEquals(1, table().getItems().size());
            ((TextField) node("campaignSearch")).setText("missing");
            assertTrue(table().getItems().isEmpty());
            ((TextField) node("campaignSearch")).clear();
            return null;
        });
    }

    @Test
    void preservesEditorAndShowsConflictWithoutRetryingWrite() throws Exception {
        saveStatus = 409;
        fx(() -> {
            table().getSelectionModel().selectFirst();
            button("Edit draft").fire();
            ((TextField) node("nameField")).setText("Unsaved draft");
            button("Save assignment").fire();
            return null;
        });
        await(() -> editorWindow() != null && !node("formFields").isDisable() && saveRequests == 1);
        fx(() -> {
            assertEquals("Unsaved draft", ((TextField) node("nameField")).getText());
            String text = ((Label) node("editorMessage")).getText();
            assertTrue(text.contains("status has changed"));
            assertFalse(text.contains("private"));
            assertEquals(1, saveRequests);
            return null;
        });
    }

    @Test
    void cancelDiscardsTheFormWithoutCreatingACampaign() throws Exception {
        fx(() -> {
            button("New assignment").fire();
            ((TextField) node("nameField")).setText("Cancelled draft");
            ((ListView<?>) node("availableEmployees")).getSelectionModel().selectFirst();
            button("Add >").fire();
            button("Cancel").fire();

            assertNull(editorWindow());
            assertEquals(0, saveRequests);
            assertEquals(1, table().getItems().size());
            assertNull(stage.getScene().lookup("#nameField"));

            button("New assignment").fire();
            assertEquals("", ((TextField) node("nameField")).getText());
            assertTrue(((ListView<?>) node("selectedEmployees")).getItems().isEmpty());
            return null;
        });
    }

    @Test
    void missingRequiredFieldsKeepTheModalOpenWithoutSendingARequest() throws Exception {
        fx(() -> {
            button("New assignment").fire();
            button("Save assignment").fire();

            assertNotNull(editorWindow());
            assertTrue(((Label) node("editorMessage")).getText().contains("Enter a name"));
            assertEquals(0, saveRequests);
            assertFalse(node("formFields").isDisable());
            return null;
        });
    }

    private Window editorWindow() {
        return Window.getWindows().stream()
                .filter(window -> window.isShowing() && window.getScene() != null)
                .filter(window -> window.getScene().lookup("#editorRoot") != null)
                .findFirst().orElse(null);
    }

    private javafx.scene.Node node(String id) {
        Window modal = editorWindow();
        if (modal != null) {
            modal.getScene().getRoot().applyCss();
            javafx.scene.Node found = modal.getScene().lookup("#" + id);
            if (found != null) {
                return found;
            }
        }
        return stage.getScene().lookup("#" + id);
    }

    @SuppressWarnings("unchecked")
    private TableView<Campaign> table() {
        return (TableView<Campaign>) node("campaignsTable");
    }

    private Button button(String text) {
        Window modal = editorWindow();
        Parent root = modal == null ? stage.getScene().getRoot() : modal.getScene().getRoot();
        root.applyCss();
        return root.lookupAll(".button").stream()
                .filter(Button.class::isInstance).map(Button.class::cast)
                .filter(button -> button.getText().equals(text)).findFirst().orElseThrow();
    }

    private void await(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < deadline) {
            if (fx(() -> {
                stage.getScene().getRoot().applyCss();
                return condition.call();
            })) {
                return;
            }
            Thread.sleep(20);
        }
        fail("Timed out waiting for the JavaFX operation: " + fx(() -> stage.getTitle() + " | "
                + stage.getScene().getRoot().lookupAll(".label").stream()
                .filter(Label.class::isInstance).map(Label.class::cast).map(Label::getText).toList()));
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
