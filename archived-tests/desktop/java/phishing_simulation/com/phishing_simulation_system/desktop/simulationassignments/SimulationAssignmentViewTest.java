package phishing_simulation.com.phishing_simulation_system.desktop.simulationassignments;

import phishing_simulation.com.phishing_simulation_system.desktop.client.DesktopClient;
import phishing_simulation.com.phishing_simulation_system.desktop.client.DesktopSession;
import phishing_simulation.com.phishing_simulation_system.desktop.client.FakeDesktopClient;

import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Test;
import phishing_simulation.com.phishing_simulation_system.desktop.api.*;
import phishing_simulation.com.phishing_simulation_system.desktop.api.CampaignDto.*;
import phishing_simulation.com.phishing_simulation_system.fxcontrollers.common.ViewLoader;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

/** Migrated assignment view checks: real FXML with controllable asynchronous API completions. */
class SimulationAssignmentViewTest {
    private final StackPane root = new StackPane();
    private javafx.stage.Stage stage;
    private javafx.scene.Parent editor;
    private static void fx(Runnable action) throws Exception {
        var task = new FutureTask<Void>(() -> { action.run(); return null; });
        Platform.runLater(task); task.get(10, TimeUnit.SECONDS);
    }
    private void fire(String id) { ((Button) root.lookup("#" + id)).fire(); }
    private void confirmDelete() {
        Platform.runLater(() -> List.copyOf(javafx.stage.Window.getWindows()).forEach(window -> {
            if (window.getScene() != null && window.getScene().getRoot() instanceof DialogPane dialog)
                ((Button) dialog.lookupButton(ButtonType.OK)).fire();
        }));
        fire("deleteAssignmentButton");
    }
    private javafx.scene.Node lookup(String id) {
        var node = root.lookup("#" + id);
        return node == null && editor != null ? editor.lookup("#" + id) : node;
    }
    private TextField text(String id) { return (TextField) lookup(id); }
    @SuppressWarnings("unchecked") private <T> ComboBox<T> combo(String id) { return (ComboBox<T>) lookup(id); }
    @SuppressWarnings("unchecked") private <T> ListView<T> list(String id) { return (ListView<T>) lookup(id); }
    @SuppressWarnings("unchecked") private TableView<CampaignDto> table() { return (TableView<CampaignDto>) root.lookup("#assignmentsTableView"); }
    private static CampaignDto campaign(String name, String state) {
        return new CampaignDto(10, name, state, 1, 1, 2, "2030-07-10T06:00:00Z", "2030-07-10T14:00:00Z",
                "2026-10-22T00:00:00Z", List.of(3L), null, null);
    }
    @Test void selectionsErrorsBusyConflictsSearchAndSessionDisposal() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        Api api = new Api();
        DesktopSession session = new DesktopSession(() -> api, Platform::runLater);
        SimulationAssignmentsController controller = new SimulationAssignmentsController(session, Clock.fixed(Instant.parse("2026-10-22T00:00:00Z"), ZoneOffset.UTC));
        try {
            fx(() -> session.login("a", "manager", "secret"));
            fx(() -> {
                try { ViewLoader.show(root, "/mvp/simulationAssignments-view.fxml", SimulationAssignmentsController.class, () -> controller); }
                catch (Exception e) { throw new RuntimeException(e); }
                stage = new javafx.stage.Stage(); stage.setScene(new javafx.scene.Scene(root, 1200, 800)); stage.show();
                assertEquals(4, api.calls.size());
                fire("newAssignmentButton");
                root.applyCss(); root.layout();
                editor = (javafx.scene.Parent) root.lookup("#assignmentEditorPanel");
                assertTrue(root.lookup("#saveAssignmentButton").isDisabled());
            });
            api.finishChoices(); api.last("GET", "/api/campaigns").complete(new CampaignDto[]{campaign("First", "DRAFT")});
            fx(() -> {
                assertEquals(1, table().getItems().size());
                combo("templateComboBox").getSelectionModel().selectFirst();
                combo("analystComboBox").getSelectionModel().selectFirst();
                list("availableEmployeesListView").getSelectionModel().selectFirst(); fire("addEmployeeButton");
                assertEquals(1, list("selectedEmployeesListView").getItems().size());
                text("employeeSearchField").setText("missing");
                assertEquals(1, list("selectedEmployeesListView").getItems().size());
                text("campaignNameField").setText("Keep my input");
                ((DatePicker) root.lookup("#startDatePicker")).setValue(LocalDate.of(2030, 7, 10));
                ((DatePicker) root.lookup("#endDatePicker")).setValue(LocalDate.of(2030, 7, 10));
                DatePicker startPicker = (DatePicker) root.lookup("#startDatePicker");
                startPicker.getEditor().setText("invalid date");
                fire("saveAssignmentButton");
                assertEquals(0, api.count("POST"));
                assertTrue(((Label) root.lookup("#editorMessage")).getText().contains("Start date"));
                assertEquals("invalid date", startPicker.getEditor().getText());
                startPicker.setValue(null);
                startPicker.setValue(LocalDate.of(2030, 7, 10));
                DatePicker endPicker = (DatePicker) root.lookup("#endDatePicker");
                endPicker.getEditor().setText("invalid end date");
                fire("saveAssignmentButton");
                assertEquals(0, api.count("POST"));
                assertTrue(((Label) root.lookup("#editorMessage")).getText().contains("End date"));
                endPicker.setValue(null);
                endPicker.setValue(LocalDate.of(2030, 7, 10));
                fire("saveAssignmentButton"); fire("saveAssignmentButton");
                assertEquals(1, api.count("POST"));
                Input body = (Input) api.last("POST", "/api/campaigns").body;
                assertEquals("2030-07-10T06:00:00Z", body.startsAt());
                assertEquals(List.of(3L), body.employeeIds());
                assertTrue(root.lookup("#assignmentEditorPanel").isDisabled());
            });
            // A pending HTTP request leaves FX available, while a 400 preserves the whole editor.
            api.last("POST", "/api/campaigns").fail(new ApiException(400, "INVALID_FIELDS", "Check fields", Map.of("name", "Already used"), "ref"));
            fx(() -> {
                assertEquals("Keep my input", text("campaignNameField").getText());
                assertTrue(((Label) root.lookup("#editorMessage")).getText().contains("name: Already used"));
                assertFalse(root.lookup("#saveAssignmentButton").isDisabled());
                fire("saveAssignmentButton");
            });
            api.last("POST", "/api/campaigns").fail(new ApiException(0, "TIMEOUT", "Timed out", Map.of(), null));
            fx(() -> {
                assertEquals("Keep my input", text("campaignNameField").getText());
                long commands = api.count("POST");
                fire("saveAssignmentButton");
                assertEquals(commands, api.count("POST"), "Unknown outcome must block another POST");
                assertTrue(root.lookup("#reviewSaveButton").isDisabled());
            });
            api.last("GET", "/api/campaigns").complete(new CampaignDto[]{campaign("Possibly saved", "DRAFT")});
            fx(() -> {
                assertTrue(root.lookup("#saveAssignmentButton").isDisabled());
                assertFalse(root.lookup("#reviewSaveButton").isDisabled());
                Platform.runLater(() -> List.copyOf(javafx.stage.Window.getWindows()).forEach(window -> {
                    if (window.getScene() != null && window.getScene().getRoot() instanceof DialogPane dialog) {
                        ButtonType allow = dialog.getButtonTypes().stream()
                                .filter(type -> type.getText().equals("Allow another save")).findFirst().orElseThrow();
                        ((Button) dialog.lookupButton(allow)).fire();
                    }
                }));
                fire("reviewSaveButton");
                assertEquals("Keep my input", text("campaignNameField").getText());
                fire("saveAssignmentButton");
            });
            api.last("POST", "/api/campaigns").complete(campaign("Saved", "DRAFT"));
            fx(() -> assertTrue(text("campaignNameField").getText().isEmpty()));
            api.finishChoices(); api.last("GET", "/api/campaigns").complete(new CampaignDto[]{campaign("Saved", "DRAFT")});
            fx(() -> { table().getSelectionModel().selectFirst(); fire("editAssignmentButton"); });
            api.last("GET", "/api/campaigns/10").complete(campaign("Saved", "DRAFT"));
            fx(() -> {
                assertEquals("09:00", text("startTimeField").getText());
                assertEquals(1, list("selectedEmployeesListView").getItems().size());
                text("campaignNameField").setText("Edited");
                fire("refreshAssignmentsButton");
            });
            api.finishChoices(); api.last("GET", "/api/campaigns").complete(new CampaignDto[]{campaign("Saved", "DRAFT")});
            fx(() -> {
                assertEquals(3, ((User) list("selectedEmployeesListView").getItems().getFirst()).id());
                assertTrue(list("availableEmployeesListView").getItems().isEmpty());
                fire("saveAssignmentButton");
                assertEquals("Edited", ((Input) api.last("PUT", "/api/campaigns/10").body).name());
            });
            api.last("PUT", "/api/campaigns/10").fail(new ApiException(409, "CONFLICT", "No longer draft", Map.of(), null));
            fx(() -> {
                assertEquals("Edited", text("campaignNameField").getText());
                assertTrue(((Label) root.lookup("#editorMessage")).getText().contains("reload"));
                assertTrue(root.lookup("#saveAssignmentButton").isDisabled());
            });
            api.last("GET", "/api/campaigns").complete(new CampaignDto[]{campaign("Saved", "ACTIVE")});
            fx(() -> {
                table().getSelectionModel().selectFirst();
                assertTrue(root.lookup("#editAssignmentButton").isDisabled());
                assertTrue(root.lookup("#deleteAssignmentButton").isDisabled());
                fire("viewAssignmentButton");
            });
            api.last("GET", "/api/campaigns/10").complete(campaign("Saved", "ACTIVE"));
            fx(() -> {
                assertTrue(root.lookup("#assignmentEditorPanel").isDisabled());
                fire("refreshAssignmentsButton");
            });
            Call refreshed = api.last("GET", "/api/campaigns");
            fx(() -> {
                long before = api.calls.size();
                text("assignmentSearchField").setText("new");
                assertTrue(table().getItems().isEmpty(), "Search filters the loaded snapshot immediately");
                assertEquals(before, api.calls.size(), "Local search must not issue HTTP");
            });
            refreshed.complete(new CampaignDto[]{campaign("New campaign", "DRAFT")});
            fx(() -> {
                assertEquals("New campaign", table().getItems().getFirst().name());
                table().getSelectionModel().selectFirst(); confirmDelete();
                assertTrue(root.lookup("#deleteAssignmentButton").isDisabled());
            });
            api.last("DELETE", "/api/campaigns/10").fail(new ApiException(409, "CONFLICT", "No longer draft", Map.of(), null));
            fx(() -> assertTrue(((Label) root.lookup("#editorMessage")).getText().contains("reload")));
            api.last("GET", "/api/campaigns").complete(new CampaignDto[]{campaign("New campaign", "COMPLETED")});
            fx(() -> {
                table().getSelectionModel().selectFirst();
                assertTrue(root.lookup("#editAssignmentButton").isDisabled());
                assertTrue(root.lookup("#deleteAssignmentButton").isDisabled());
                fire("refreshAssignmentsButton");
            });
            api.finishChoices(); api.last("GET", "/api/campaigns").complete(new CampaignDto[]{campaign("New draft", "DRAFT")});
            fx(() -> { table().getSelectionModel().selectFirst(); confirmDelete(); });
            api.last("DELETE", "/api/campaigns/10").complete(null);
            fx(() -> assertTrue(text("campaignNameField").getText().isEmpty()));
            api.last("GET", "/api/campaigns").complete(new CampaignDto[]{});
            api.finishChoices();
            fx(() -> {
                combo("statusFilterComboBox").setValue("COMPLETED");
                fire("refreshAssignmentsButton");
            });
            api.last("GET", "/api/campaigns").complete(new CampaignDto[]{campaign("New draft", "DRAFT"), campaign("New done", "COMPLETED")});
            fx(() -> assertEquals(List.of("New done"), table().getItems().stream().map(CampaignDto::name).toList()));
            fx(session::logout);
            api.finishChoices();
            fx(() -> {
                assertTrue(table().getItems().isEmpty());
                assertTrue(list("selectedEmployeesListView").getItems().isEmpty());
                assertNull(combo("templateComboBox").getValue());
                assertNull(combo("analystComboBox").getValue());
                assertTrue(text("assignmentSearchField").getText().isEmpty());
                assertTrue(text("startTimeField").getText().isEmpty());
            });
        } finally { fx(() -> { session.close(); if (stage != null) stage.close(); }); Platform.exit(); }
    }
    private static final class Call {
        final String method, path; final Object body; final CompletableFuture<Object> future = new CompletableFuture<>();
        Call(String method, String path, Object body) { this.method = method; this.path = path; this.body = body; }
        void complete(Object value) { future.complete(value); }
        void fail(Throwable error) { future.completeExceptionally(error); }
    }
    private static final class Api implements DesktopClient {
        final List<Call> calls = new CopyOnWriteArrayList<>();
        final Semaphore newList = new Semaphore(0);
        public CompletionStage<SessionDto> login(String o, String e, String p) { return CompletableFuture.completedFuture(FakeDesktopClient.view(o, "CYBERSECURITY_MANAGER")); }
        public CompletionStage<SessionDto> currentSession() { return CompletableFuture.completedFuture(FakeDesktopClient.view("a", "CYBERSECURITY_MANAGER")); }
        public CompletionStage<Void> logout() { return CompletableFuture.completedFuture(null); }
        @SuppressWarnings("unchecked") public <T> CompletionStage<T> request(String method, String path, Object body, Class<T> type) {
            Call call = new Call(method, path, body); calls.add(call);
            if (path.equals("/api/campaigns") && method.equals("GET")) newList.release();
            return (CompletionStage<T>) (CompletionStage<?>) call.future;
        }
        Call last(String method, String path) { return calls.stream().filter(c -> c.method.equals(method) && c.path.equals(path)).reduce((a, b) -> b).orElseThrow(); }
        long count(String method) { return calls.stream().filter(c -> c.method.equals(method)).count(); }
        void finishChoices() {
            last("GET", "/api/templates").complete(new Template[]{new Template(1, "Template A", "Subject", 1, "Scenario", "Persona")});
            last("GET", "/api/users?role=CYBERSECURITY_ANALYST").complete(new User[]{new User(2, "Analyst A", "analyst@a.invalid", "CYBERSECURITY_ANALYST")});
            last("GET", "/api/users?role=EMPLOYEE").complete(new User[]{new User(3, "Employee A", "employee@a.invalid", "EMPLOYEE")});
        }
        public void close() {}
    }
}
