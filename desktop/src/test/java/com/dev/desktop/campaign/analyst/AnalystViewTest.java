package com.dev.desktop.campaign.analyst;

import com.dev.desktop.JavaFxToolkit;
import com.dev.desktop.api.ApiHttpClient;
import com.dev.desktop.api.LoopbackServer;
import com.dev.desktop.app.LoginFormController;
import com.dev.desktop.campaign.Campaign;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.stage.Stage;
import org.junit.jupiter.api.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Logs in as an analyst through the real login form and drives the analyst screens against a local server. */
class AnalystViewTest {
    private static final String TOKEN = "a".repeat(43);

    private HttpServer server;
    private Stage stage;
    private String previousUrl;
    private final ObjectMapper mapper = new ObjectMapper();
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private volatile String campaignStatus = "DRAFT";

    @BeforeAll
    static void startJavaFx() throws Exception {
        JavaFxToolkit.start();
    }

    @BeforeEach
    void loginAsAnalyst() throws Exception {
        previousUrl = System.getProperty(ApiHttpClient.API_URL_PROPERTY);
        server = LoopbackServer.start(exchange -> {
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            requests.add(method + " " + path);
            int status = 200;
            String response;
            if (path.equals("/auth/login")) {
                response = mapper.writeValueAsString(Map.of("accessToken", TOKEN, "tokenType", "Bearer",
                        "expiresAt", Instant.now().plusSeconds(300).toString()));
            } else if (!("Bearer " + TOKEN).equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                status = 401;
                response = "{}";
            } else if (path.equals("/auth/me")) {
                response = """
                        {"id":3,"name":"Anna","surname":"Nowak","email":"anna@example.com",
                         "role":"CYBERSECURITY_ANALYST","organization":{"id":8}}
                        """;
            } else if (method.equals("GET") && path.equals("/campaigns")) {
                response = "[" + AnalystCampaignApiClientTest.ACTIVE_CAMPAIGN.replace("\"ACTIVE\"",
                        "\"" + campaignStatus + "\"") + "]";
            } else if (method.equals("POST") && path.equals("/campaigns/7/start")) {
                campaignStatus = "ACTIVE";
                response = "";
            } else if (method.equals("GET") && path.equals("/campaigns/7/deliveries")) {
                response = "[{\"recipient\":\"jan@example.com\",\"status\":\"PENDING\",\"sentAt\":null}]";
            } else if (method.equals("GET") && path.equals("/campaigns/7/summary")) {
                response = """
                        {"campaignId":7,"targeted":1,
                         "outcomes":{"UNDETERMINED":1,"FAILED":0,"SUCCESSFUL_DETECTION":0},
                         "deliveries":{"PENDING":1,"PROCESSING":0,"SENT":0,"FAILED":0,"UNKNOWN":0},
                         "participants":[{"id":4,"name":"Jan","surname":"Test","email":"jan@example.com",
                           "state":"PENDING","outcome":"UNDETERMINED","delivery":"PENDING","sentAt":null}]}
                        """;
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
            ((TextField) login.lookup("#emailField")).setText("anna@example.com");
            ((PasswordField) login.lookup("#passwordField")).setText("secret");
            ((Button) login.lookup("#loginButton")).fire();
            return null;
        });
        await(() -> stage.getTitle() != null && stage.getTitle().endsWith(" - Analyst")
                && node("assignedSimulationsRoot") != null && !node("assignedSimulationsRoot").isDisable()
                && !campaigns().getItems().isEmpty());
    }

    @AfterEach
    void closeWindowAndServer() throws Exception {
        if (stage != null) {
            fx(() -> {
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
    void analystStartsAnAssignedDraftAndSeesItsDeliveries() throws Exception {
        fx(() -> {
            assertTrue(((Label) node("userEmail")).getText().contains("anna@example.com"));
            campaigns().getSelectionModel().selectFirst();
            assertFalse(node("startButton").isDisable());
            assertTrue(node("pauseButton").isDisable());
            assertTrue(node("sendButton").isDisable());
            ((Button) node("startButton")).fire();
            return null;
        });
        await(() -> !node("assignedSimulationsRoot").isDisable()
                && "Campaign started.".equals(((Label) node("message")).getText())
                && ((TableView<?>) node("deliveriesTable")).getItems().size() == 1);

        fx(() -> {
            assertTrue(requests.contains("POST /campaigns/7/start"));
            assertEquals("ACTIVE", campaigns().getSelectionModel().getSelectedItem().status().name());
            assertTrue(node("startButton").isDisable());
            assertFalse(node("pauseButton").isDisable());
            assertFalse(node("sendButton").isDisable());
            return null;
        });
    }

    @Test
    void resultsMenuShowsTheAssignedCampaignSummary() throws Exception {
        fx(() -> {
            menuButton("Results").fire();
            return null;
        });
        await(() -> node("resultsStatisticsRoot") != null && !node("resultsStatisticsRoot").isDisable()
                && !((ComboBox<?>) node("campaignFilterComboBox")).getItems().isEmpty());

        fx(() -> {
            ((ComboBox<?>) node("campaignFilterComboBox")).getSelectionModel().selectFirst();
            return null;
        });
        await(() -> "1".equals(((Label) node("targetedValueLabel")).getText()));
        assertTrue(requests.contains("GET /campaigns/7/summary"));

        fx(() -> {
            menuButton("Assigned simulations").fire();
            assertNotNull(node("assignedSimulationsRoot"));
            return null;
        });
    }

    @SuppressWarnings("unchecked")
    private TableView<Campaign> campaigns() {
        return (TableView<Campaign>) node("campaignsTable");
    }

    private Node node(String id) {
        return stage.getScene().lookup("#" + id);
    }

    private Button menuButton(String text) {
        return ((Parent) node("navigation")).getChildrenUnmodifiable().stream()
                .map(Button.class::cast).filter(button -> button.getText().equals(text)).findFirst().orElseThrow();
    }

    private void await(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < deadline) {
            if (fx(condition)) {
                return;
            }
            Thread.sleep(20);
        }
        fail("Timed out waiting for the JavaFX operation: " + fx(() -> stage.getTitle()));
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
