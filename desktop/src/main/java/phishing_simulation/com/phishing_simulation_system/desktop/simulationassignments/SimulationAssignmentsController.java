package phishing_simulation.com.phishing_simulation_system.desktop.simulationassignments;

import phishing_simulation.com.phishing_simulation_system.desktop.common.CampaignTime;
import phishing_simulation.com.phishing_simulation_system.desktop.client.DesktopClient;
import phishing_simulation.com.phishing_simulation_system.desktop.client.DesktopSession;

import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import phishing_simulation.com.phishing_simulation_system.desktop.api.ApiException;
import phishing_simulation.com.phishing_simulation_system.desktop.api.CampaignDto;
import phishing_simulation.com.phishing_simulation_system.desktop.api.CampaignDto.Input;
import phishing_simulation.com.phishing_simulation_system.desktop.api.CampaignDto.Template;
import phishing_simulation.com.phishing_simulation_system.desktop.api.CampaignDto.User;

import java.time.Clock;
import java.time.LocalDate;
import java.time.DateTimeException;
import phishing_simulation.com.phishing_simulation_system.desktop.common.ErrorMessages;
import static phishing_simulation.com.phishing_simulation_system.desktop.common.ScreenLifecycle.dispose;
import java.util.*;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * All methods and session callbacks run on FX; HTTP work belongs to DesktopClient.
 */
public final class SimulationAssignmentsController implements AutoCloseable {
    private final DesktopSession session;
    private final Clock clock;
    private final SimulationAssignmentsApi assignmentsApi = new SimulationAssignmentsApi();
    private final CreateRecovery recovery = new CreateRecovery();
    private Map<Long, Template> templatesById = Map.of();
    private Map<Long, User> analystsById = Map.of();
    private final LinkedHashMap<Long, User> selected = new LinkedHashMap<>();
    @FXML
    private TextField assignmentSearchField, campaignNameField, startTimeField, endTimeField, employeeSearchField;
    @FXML
    private ComboBox<String> statusFilterComboBox;
    @FXML
    private ComboBox<Template> templateComboBox;
    @FXML
    private ComboBox<User> analystComboBox;
    @FXML
    private DatePicker startDatePicker, endDatePicker;
    @FXML
    private Label assignmentCountLabel, assignmentEditorTitleLabel, selectedEmployeesCountLabel, editorMessage;
    @FXML
    private TableView<CampaignDto> assignmentsTableView;
    @FXML
    private TableColumn<CampaignDto, String> campaignNameColumn, templateColumn, analystColumn,
            scheduleColumn, employeeCountColumn, statusColumn;
    @FXML
    private ListView<User> availableEmployeesListView, selectedEmployeesListView;
    @FXML
    private SplitPane assignmentsSplitPane;
    @FXML
    private ScrollPane assignmentEditorScrollPane;
    @FXML
    private VBox assignmentEditorPanel;
    @FXML
    private Button newAssignmentButton, saveAssignmentButton, viewAssignmentButton,
            editAssignmentButton, deleteAssignmentButton, refreshAssignmentsButton, clearAssignmentButton, reviewSaveButton;
    private AutoCloseable listRequest, detailRequest, choicesRequest, mutationRequest, clearRegistration;
    private List<CampaignDto> campaigns = List.of();
    private List<User> employees = List.of();
    private Long editingId;
    private boolean mutating, reading, choicesReady, readOnly, conflicted, closed, initialized;

    public SimulationAssignmentsController(DesktopSession session) {
        this(session, Clock.systemUTC());
    }

    SimulationAssignmentsController(DesktopSession session, Clock clock) {
        this.session = session;
        this.clock = clock;
    }

    @FXML
    private void initialize() {
        column(campaignNameColumn, CampaignDto::name);
        column(templateColumn, c -> AssignmentPresentation.template(c, templatesById));
        column(analystColumn, c -> AssignmentPresentation.analyst(c, analystsById));
        column(scheduleColumn, AssignmentPresentation::schedule);
        column(employeeCountColumn, c -> Integer.toString(c.employeeIds().size()));
        column(statusColumn, CampaignDto::status);
        statusFilterComboBox.getItems().setAll("All statuses", "DRAFT", "ACTIVE", "PAUSED", "COMPLETED");
        statusFilterComboBox.setValue("All statuses");
        assignmentSearchField.textProperty().addListener((o, a, b) -> { if (!closed) renderCampaigns(); });
        statusFilterComboBox.valueProperty().addListener((o, a, b) -> { if (!closed) renderCampaigns(); });
        employeeSearchField.textProperty().addListener((o, a, b) -> renderEmployees());
        assignmentsTableView.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> updateActions());
        availableEmployeesListView.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        selectedEmployeesListView.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        clearRegistration = session.onClear(this::close);
        clearAssignment();
        assignmentsSplitPane.getItems().remove(assignmentEditorScrollPane);
        initialized = true;
        refreshAssignments();
    }

    private void column(TableColumn<CampaignDto, String> column, Function<CampaignDto, String> text) {
        column.setCellValueFactory(c -> new ReadOnlyStringWrapper(text.apply(c.getValue())));
    }

    private <T> void request(Function<DesktopClient, CompletionStage<T>> operation, Consumer<T> success, Consumer<Throwable> failure) {
        dispose(mutationRequest);
        mutationRequest = session.execute(operation, success, failure);
    }

    @FXML
    private void refreshAssignments() {
        if (closed || mutating || reading) return;
        loadAssignments();
        dispose(choicesRequest);
        choicesReady = false;
        updateActions();
        choicesRequest = session.executeRead(assignmentsApi::choices, choices -> {
            Long templateId = templateComboBox.getValue() == null ? null : templateComboBox.getValue().id();
            Long analystId = analystComboBox.getValue() == null ? null : analystComboBox.getValue().id();
            templateComboBox.getItems().setAll(choices.templates());
            analystComboBox.getItems().setAll(choices.analysts());
            templateComboBox.setValue(templateComboBox.getItems().stream().filter(t -> Objects.equals(t.id(), templateId)).findFirst().orElse(null));
            analystComboBox.setValue(analystComboBox.getItems().stream().filter(u -> Objects.equals(u.id(), analystId)).findFirst().orElse(null));
            employees = choices.employees();
            templatesById = choices.templates().stream().collect(java.util.stream.Collectors.toMap(Template::id, Function.identity()));
            analystsById = choices.analysts().stream().collect(java.util.stream.Collectors.toMap(User::id, Function.identity()));
            // IDs are the selection identity. Removed/ineligible choices are retained as unavailable IDs, never silently dropped.
            selected.replaceAll((id, old) -> employees.stream().filter(u -> u.id() == id).findFirst().orElse(old));
            choicesReady = true;
            renderEmployees();
            renderCampaigns();
            updateActions();
        }, this::showError);
    }

    private void loadAssignments() {
        dispose(listRequest);
        recovery.beginRefresh();
        updateActions();
        listRequest = session.executeRead(assignmentsApi::campaigns, rows -> {
            campaigns = List.of(rows);
            recovery.refreshed();
            renderCampaigns();
            if (recovery.uncertain()) editorMessage.setText(recovery.message());
        }, this::showError);
    }

    private void renderCampaigns() {
        CampaignDto previous = assignmentsTableView.getSelectionModel().getSelectedItem();
        assignmentsTableView.getItems().setAll(AssignmentPresentation.filter(campaigns,
                assignmentSearchField.getText(), statusFilterComboBox.getValue(), templatesById, analystsById));
        if (previous != null) assignmentsTableView.getItems().stream().filter(c -> c.id() == previous.id()).findFirst()
                .ifPresent(c -> assignmentsTableView.getSelectionModel().select(c));
        if (editingId != null && campaigns.stream().noneMatch(c -> c.id() == editingId && "DRAFT".equals(c.status()))) {
            conflicted = true;
            editorMessage.setText("Campaign is no longer an editable draft. Your entries are preserved. Select View to reload server state.");
        }
        assignmentCountLabel.setText(assignmentsTableView.getItems().size() + " assignments");
        updateActions();
    }

    private void renderEmployees() {
        String query = employeeSearchField.getText().strip().toLowerCase(Locale.ROOT);
        availableEmployeesListView.getItems().setAll(employees.stream().filter(u -> !selected.containsKey(u.id()))
                .filter(u -> u.toString().toLowerCase(Locale.ROOT).contains(query)).toList());
        selectedEmployeesListView.getItems().setAll(selected.values());
        selectedEmployeesCountLabel.setText(selected.size() + " employees selected");
    }

    @FXML
    private void addEmployees() {
        if (readOnly || mutating) return;
        List.copyOf(availableEmployeesListView.getSelectionModel().getSelectedItems()).forEach(u -> selected.put(u.id(), u));
        renderEmployees();
    }

    @FXML
    private void removeEmployees() {
        if (readOnly || mutating) return;
        List.copyOf(selectedEmployeesListView.getSelectionModel().getSelectedItems()).forEach(u -> selected.remove(u.id()));
        renderEmployees();
    }

    private void updateActions() {
        CampaignDto c = assignmentsTableView.getSelectionModel().getSelectedItem();
        if (closed) return;
        boolean busy = mutating || reading;
        newAssignmentButton.setDisable(busy);
        refreshAssignmentsButton.setDisable(busy);
        viewAssignmentButton.setDisable(busy || !choicesReady || c == null);
        editAssignmentButton.setDisable(busy || !choicesReady || c == null || !"DRAFT".equals(c.status()));
        deleteAssignmentButton.setDisable(busy || c == null || !"DRAFT".equals(c.status()));
        assignmentEditorPanel.setDisable(busy || readOnly);
        saveAssignmentButton.setDisable(!choicesReady || conflicted || recovery.uncertain());
        reviewSaveButton.setVisible(recovery.uncertain());
        reviewSaveButton.setManaged(recovery.uncertain());
        reviewSaveButton.setDisable(busy || !recovery.canAcknowledge());
    }

    @FXML
    private void openNewAssignmentMenu() {
        if (mutating || reading) return;
        clearAssignment();
        showEditor();
    }

    private void showEditor() {
        if (!assignmentsSplitPane.getItems().contains(assignmentEditorScrollPane))
            assignmentsSplitPane.getItems().add(assignmentEditorScrollPane);
        assignmentsSplitPane.setDividerPositions(0.59);
    }

    @FXML
    private void clearAssignment() {
        if (closed || mutating || reading) return;
        recovery.clear();
        dispose(detailRequest);
        editingId = null;
        readOnly = false;
        conflicted = false;
        campaignNameField.clear();
        templateComboBox.setValue(null);
        analystComboBox.setValue(null);
        templateComboBox.setPromptText("Select a template");
        analystComboBox.setPromptText("Select an analyst");
        LocalDate tomorrow = LocalDate.now(clock.withZone(CampaignTime.ZONE)).plusDays(1);
        startDatePicker.setValue(tomorrow);
        endDatePicker.setValue(tomorrow);
        startTimeField.setText("09:00");
        endTimeField.setText("17:00");
        selected.clear();
        employeeSearchField.clear();
        renderEmployees();
        editorMessage.setText("");
        assignmentEditorTitleLabel.setText("New Assignment");
        updateActions();
    }

    @FXML
    private void viewAssignment() {
        readSelected(false);
    }

    @FXML
    private void editAssignment() {
        readSelected(true);
    }

    private void readSelected(boolean edit) {
        CampaignDto selectedCampaign = assignmentsTableView.getSelectionModel().getSelectedItem();
        if (selectedCampaign == null || mutating || reading || !choicesReady) return;
        dispose(detailRequest);
        reading = true;
        updateActions();
        detailRequest = session.executeRead(api -> assignmentsApi.read(api, selectedCampaign.id()), c -> {
            reading = false;
            clearAssignment();
            editingId = edit ? c.id() : null;
            readOnly = !edit || !"DRAFT".equals(c.status());
            campaignNameField.setText(c.name());
            templateComboBox.setValue(templateComboBox.getItems().stream().filter(t -> t.id() == c.templateId()).findFirst().orElse(null));
            analystComboBox.setValue(analystComboBox.getItems().stream().filter(u -> u.id() == c.analystId()).findFirst().orElse(null));
            if (templateComboBox.getValue() == null)
                templateComboBox.setPromptText("Unavailable template #" + c.templateId());
            if (analystComboBox.getValue() == null)
                analystComboBox.setPromptText("Unavailable analyst #" + c.analystId());
            var start = CampaignTime.display(c.startsAt());
            var end = CampaignTime.display(c.endsAt());
            startDatePicker.setValue(start.toLocalDate());
            endDatePicker.setValue(end.toLocalDate());
            startTimeField.setText(start.toLocalTime().toString());
            endTimeField.setText(end.toLocalTime().toString());
            c.employeeIds().forEach(id -> selected.put(id, employees.stream().filter(u -> u.id() == id).findFirst()
                    .orElse(new User(id, "Unavailable employee #" + id, "", "EMPLOYEE"))));
            renderEmployees();
            assignmentEditorTitleLabel.setText((readOnly ? "Assignment Details: " : "Edit Assignment: ") + c.status());
            editorMessage.setText(edit && readOnly ? "The server reports this campaign is no longer a draft. Editing is unavailable." : "");
            showEditor();
            updateActions();
        }, e -> {
            reading = false;
            showError(e);
            updateActions();
        });
    }

    @FXML
    private void createAssignment() {
        if (closed || mutating || reading || readOnly || conflicted || recovery.uncertain() || !choicesReady) return;
        try {
            commitDate(startDatePicker, "Start date");
            commitDate(endDatePicker, "End date");
            var input = AssignmentPresentation.input(campaignNameField.getText(), templateComboBox.getValue(),
                    analystComboBox.getValue(), startDatePicker.getValue(), startTimeField.getText(),
                    endDatePicker.getValue(), endTimeField.getText(), selected.keySet());
            Long savedId = editingId;
            mutating = true;
            editorMessage.setText("Saving...");
            updateActions();
            request(api -> assignmentsApi.save(api, savedId, input), c -> mutationSucceeded(), error -> {
                if (savedId == null && CreateRecovery.outcomeUnknown(error)) {
                    recovery.markUnknown();
                    mutating = false;
                    editorMessage.setText(recovery.message());
                    loadAssignments();
                } else mutationFailed(error);
            });
        } catch (IllegalArgumentException e) {
            editorMessage.setText(e.getMessage());
        }
    }

    @FXML
    private void deleteAssignment() {
        CampaignDto c = assignmentsTableView.getSelectionModel().getSelectedItem();
        if (c == null || mutating || reading || !"DRAFT".equals(c.status())) return;
        Alert confirmation = new Alert(Alert.AlertType.CONFIRMATION, "Delete " + c.name() + "?", ButtonType.OK, ButtonType.CANCEL);
        if (confirmation.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK || closed) return;
        mutating = true;
        updateActions();
        request(api -> assignmentsApi.delete(api, c.id()), ignored -> mutationSucceeded(), this::mutationFailed);
    }

    private void mutationSucceeded() {
        mutating = false;
        clearAssignment();
        assignmentsSplitPane.getItems().remove(assignmentEditorScrollPane);
        refreshAssignments();
    }

    private void mutationFailed(Throwable error) {
        mutating = false;
        showError(error);
        if (error instanceof ApiException api && api.status() == 409) {
            conflicted = true;
            editorMessage.setText(editorMessage.getText() + " Campaign changed on the server. List refreshed; your entries are preserved. Select View or Edit to reload before retrying.");
            loadAssignments();
        }
        updateActions();
    }

    private void showError(Throwable error) {
        String message = ErrorMessages.describe(error, "Request failed. Your entries are preserved. Please try again.");
        editorMessage.setText(message + (recovery.uncertain() ? " " + recovery.message() : ""));
        updateActions();
    }

    private static void commitDate(DatePicker picker, String field) {
        try {
            picker.commitValue();
        } catch (DateTimeException error) {
            throw new IllegalArgumentException(field + ": enter a valid date.", error);
        }
    }

    @FXML
    private void reviewSaveOutcome() {
        if (closed || mutating || reading || !recovery.canAcknowledge()) return;
        ButtonType retry = new ButtonType("Allow another save");
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION,
                "Review the refreshed campaigns before continuing. The previous save may have succeeded. "
                        + "Another save can create a duplicate. Allow another save only after checking the outcome.",
                retry, ButtonType.CANCEL);
        alert.setHeaderText("Unknown campaign save outcome");
        if (alert.showAndWait().orElse(ButtonType.CANCEL) != retry || closed) return;
        if (!recovery.canAcknowledge()) return;
        recovery.acknowledge();
        editorMessage.setText("Another save is enabled after your review. Your entries are preserved.");
        updateActions();
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        dispose(listRequest);
        dispose(detailRequest);
        dispose(choicesRequest);
        dispose(mutationRequest);
        dispose(clearRegistration);
        campaigns = List.of();
        employees = List.of();
        selected.clear();
        templatesById = Map.of();
        analystsById = Map.of();
        recovery.clear();
        if (!initialized) return;
        assignmentsTableView.getItems().clear();
        templateComboBox.getItems().clear();
        analystComboBox.getItems().clear();
        templateComboBox.setValue(null);
        analystComboBox.setValue(null);
        templateComboBox.setPromptText("");
        analystComboBox.setPromptText("");
        availableEmployeesListView.getItems().clear();
        selectedEmployeesListView.getItems().clear();
        campaignNameField.clear();
        assignmentSearchField.clear();
        employeeSearchField.clear();
        startDatePicker.setValue(null);
        endDatePicker.setValue(null);
        startTimeField.clear();
        endTimeField.clear();
        editingId = null;
        editorMessage.setText("");
        assignmentEditorTitleLabel.setText("");
    }

}
