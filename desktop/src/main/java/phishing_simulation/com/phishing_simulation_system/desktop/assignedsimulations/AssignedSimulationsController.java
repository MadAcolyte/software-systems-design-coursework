package phishing_simulation.com.phishing_simulation_system.desktop.assignedsimulations;

import phishing_simulation.com.phishing_simulation_system.desktop.client.DesktopSession;

import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import phishing_simulation.com.phishing_simulation_system.desktop.assignedsimulations.AssignedSimulationsApi.CampaignAction;
import phishing_simulation.com.phishing_simulation_system.desktop.assignedsimulations.AssignedSimulationsApi.CampaignDetails;
import phishing_simulation.com.phishing_simulation_system.desktop.api.ApiException;
import phishing_simulation.com.phishing_simulation_system.desktop.api.CampaignDto;
import phishing_simulation.com.phishing_simulation_system.desktop.api.ExecutionDto;
import phishing_simulation.com.phishing_simulation_system.desktop.api.ExecutionDto.Participant;
import phishing_simulation.com.phishing_simulation_system.desktop.api.ExecutionDto.Participants;
import phishing_simulation.com.phishing_simulation_system.desktop.api.ExecutionDto.Summary;

import java.util.Arrays;
import static phishing_simulation.com.phishing_simulation_system.desktop.common.ScreenLifecycle.dispose;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

public final class AssignedSimulationsController implements AutoCloseable {
    private static final String ALL_STATUSES = "All statuses";

    private final DesktopSession session;
    private final AssignedSimulationsApi assignmentsApi = new AssignedSimulationsApi();

    @FXML private TableView<CampaignDto> assignmentsTableView;
    @FXML private TableColumn<CampaignDto, String> nameColumn, scheduleColumn, countColumn, statusColumn;
    @FXML private TableView<Participant> participantsTableView;
    @FXML private TableColumn<Participant, String> employeeColumn, participantStateColumn, outcomeColumn, sentColumn;
    @FXML private Label organizationLabel, detailLabel, snapshotLabel, progressLabel, messageLabel, pageLabel;
    @FXML private TextField assignmentSearchField;
    @FXML private ComboBox<String> statusFilterComboBox;
    @FXML private Label assignmentCountLabel;
    @FXML private ProgressBar deliveryProgress;
    @FXML private Button refreshButton, startButton, pauseButton, resumeButton, completeButton, nextButton;

    private AutoCloseable clearRegistration, listRequest, detailRequest, pageRequest, actionRequest;
    private CampaignDto selectedCampaign;
    private List<CampaignDto> assignedCampaigns = List.of();
    private ExecutionDto selectedExecution;
    private boolean loading, submittingAction, closed, updatingAssignmentSelection, initialized;
    private boolean hasMoreParticipants;
    private long lastParticipantId;

    public AssignedSimulationsController(DesktopSession session) {
        this.session = session;
    }

    @FXML
    private void initialize() {
        configureTableColumns();
        configureFilters();
        organizationLabel.setText("Organization: " + session.state().user().organizationCode() + " | Europe/Vilnius");
        assignmentsTableView.getSelectionModel().selectedItemProperty()
                .addListener((observable, previousCampaign, currentCampaign) -> {
                    if (!updatingAssignmentSelection) {
                        selectedCampaign = currentCampaign;
                        loadDetails();
                    }
                });

        clearRegistration = session.onClear(this::close);
        initialized = true;
        refresh();
    }

    private void configureTableColumns() {
        column(nameColumn, CampaignDto::name);
        column(scheduleColumn, AssignedSimulationsPresentation::schedule);
        column(countColumn, campaign -> Integer.toString(campaign.employeeIds().size()));
        column(statusColumn, CampaignDto::status);

        column(employeeColumn, participant -> "Employee #" + participant.employeeId());
        column(participantStateColumn, Participant::state);
        column(outcomeColumn, Participant::outcome);
        column(sentColumn, participant -> AssignedSimulationsPresentation.time(participant.sentAt()));
    }

    private void configureFilters() {
        statusFilterComboBox.getItems().setAll(ALL_STATUSES, "DRAFT", "ACTIVE", "PAUSED", "COMPLETED");
        statusFilterComboBox.setValue(ALL_STATUSES);

        assignmentSearchField.textProperty()
                .addListener((observable, previousText, currentText) -> filterAssignments());
        statusFilterComboBox.valueProperty()
                .addListener((observable, previousStatus, currentStatus) -> filterAssignments());
    }

    @FXML
    private void refresh() {
        if (closed || submittingAction) {
            return;
        }

        dispose(listRequest);
        dispose(detailRequest);
        dispose(pageRequest);

        selectedExecution = null;
        loading = true;
        clearDetails();
        updateControlAvailability();

        Long selectedCampaignId = selectedCampaign == null ? null : selectedCampaign.id();
        listRequest = session.executeRead(
                assignmentsApi::loadAssignments,
                loadedCampaigns -> handleAssignmentsLoaded(loadedCampaigns, selectedCampaignId),
                this::handleAssignmentsLoadFailed);
    }

    private void handleAssignmentsLoaded(CampaignDto[] loadedCampaigns, Long selectedCampaignId) {
        // Verify ownership before displaying the backend's assigned campaigns.
        assignedCampaigns = Arrays.stream(loadedCampaigns)
                .filter(assignment -> assignment.analystId() == session.state().user().userId())
                .toList();
        updateAssignmentTable(selectedCampaignId);
        loadDetails();
    }

    private void handleAssignmentsLoadFailed(Throwable error) {
        selectedCampaign = null;
        assignedCampaigns = List.of();
        updateAssignmentTable(null);
        loading = false;
        showError(error);
        updateControlAvailability();
    }

    private void updateAssignmentTable(Long selectedCampaignId) {
        String searchQuery = assignmentSearchField.getText().strip().toLowerCase(Locale.ROOT);
        String selectedStatus = statusFilterComboBox.getValue();
        List<CampaignDto> visibleAssignments = assignedCampaigns.stream()
                .filter(assignment -> ALL_STATUSES.equals(selectedStatus) || assignment.status().equals(selectedStatus))
                .filter(assignment -> assignment.name().toLowerCase(Locale.ROOT).contains(searchQuery))
                .toList();

        updatingAssignmentSelection = true;
        try {
            assignmentsTableView.getItems().setAll(visibleAssignments);
            selectedCampaign = visibleAssignments.stream()
                    .filter(assignment -> Objects.equals(assignment.id(), selectedCampaignId))
                    .findFirst()
                    .orElse(null);
            assignmentsTableView.getSelectionModel().select(selectedCampaign);
            assignmentCountLabel.setText(visibleAssignments.size() + " assignments");
        } finally {
            updatingAssignmentSelection = false;
        }
    }

    private void filterAssignments() {
        if (closed) {
            return;
        }

        Long previousCampaignId = selectedCampaign == null ? null : selectedCampaign.id();
        updateAssignmentTable(previousCampaignId);
        Long currentCampaignId = selectedCampaign == null ? null : selectedCampaign.id();
        if (!Objects.equals(previousCampaignId, currentCampaignId)) {
            loadDetails();
        }
    }

    private void loadDetails() {
        dispose(detailRequest);
        dispose(pageRequest);
        selectedExecution = null;
        clearDetails();

        if (closed || selectedCampaign == null) {
            loading = false;
            updateControlAvailability();
            return;
        }

        loading = true;
        updateControlAvailability();

        long campaignId = selectedCampaign.id();
        detailRequest = session.executeRead(
                client -> assignmentsApi.loadDetails(client, campaignId),
                this::handleDetailsLoaded,
                this::handleReadFailed);
    }

    private void handleDetailsLoaded(CampaignDetails details) {
        selectedCampaign = details.campaign();
        selectedExecution = details.execution();

        detailLabel.setText(AssignedSimulationsPresentation.campaignDetails(selectedCampaign));
        snapshotLabel.setText(AssignedSimulationsPresentation.templateSnapshot(selectedExecution));
        updateDeliveryProgress(details.summary());
        loadPage(0);
    }

    private void updateDeliveryProgress(Summary summary) {
        progressLabel.setText(AssignedSimulationsPresentation.deliverySummary(selectedExecution, summary));
        double deliveryFraction = summary.targeted() == 0
                ? 0
                : (double) summary.confirmedSent() / summary.targeted();
        deliveryProgress.setProgress(deliveryFraction);
    }

    private void loadPage(long afterParticipantId) {
        dispose(pageRequest);
        loading = true;
        updateControlAvailability();

        long campaignId = selectedCampaign.id();
        pageRequest = session.executeRead(
                client -> assignmentsApi.loadParticipants(client, campaignId, afterParticipantId),
                page -> handleParticipantsLoaded(page, afterParticipantId),
                this::handleReadFailed);
    }

    private void handleParticipantsLoaded(Participants page, long afterParticipantId) {
        participantsTableView.getItems().setAll(page.items());
        lastParticipantId = page.items().isEmpty() ? afterParticipantId : page.items().getLast().id();
        String moreAvailable = page.truncated() ? "; more available" : "";
        pageLabel.setText("Showing " + page.items().size() + " participants" + moreAvailable);

        hasMoreParticipants = page.truncated();
        loading = false;
        updateControlAvailability();
    }

    @FXML
    private void nextPage() {
        if (closed || loading || submittingAction || selectedCampaign == null || !hasMoreParticipants) {
            return;
        }
        loadPage(lastParticipantId);
    }

    @FXML
    private void start() {
        submitCampaignAction(CampaignAction.START);
    }

    @FXML
    private void pause() {
        submitCampaignAction(CampaignAction.PAUSE);
    }

    @FXML
    private void resume() {
        submitCampaignAction(CampaignAction.RESUME);
    }

    @FXML
    private void complete() {
        if (!canSubmitAction(CampaignAction.COMPLETE)) {
            return;
        }
        if (confirmCampaignCompletion()) {
            submitCampaignAction(CampaignAction.COMPLETE);
        }
    }

    private boolean confirmCampaignCompletion() {
        String message = AssignedSimulationsPresentation.completionPrompt(selectedCampaign);
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.OK, ButtonType.CANCEL);
        alert.setHeaderText("Complete campaign");
        return alert.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    private boolean canSubmitAction(CampaignAction action) {
        if (closed || loading || submittingAction || selectedCampaign == null || selectedExecution == null) {
            return false;
        }
        return switch (action) {
            case START -> selectedExecution.canStart();
            case PAUSE -> selectedExecution.canPause();
            case RESUME -> selectedExecution.canResume();
            case COMPLETE -> selectedExecution.canComplete();
        };
    }

    private void submitCampaignAction(CampaignAction action) {
        if (!canSubmitAction(action)) {
            return;
        }

        submittingAction = true;
        updateControlAvailability();
        messageLabel.setText("Submitting " + action.apiValue() + "...");

        long campaignId = selectedCampaign.id();
        actionRequest = session.execute(
                client -> assignmentsApi.submitAction(client, campaignId, action),
                ignored -> handleActionSubmitted(action),
                this::handleActionFailed);
    }

    private void handleActionSubmitted(CampaignAction action) {
        submittingAction = false;
        messageLabel.setText("Server accepted " + action.apiValue() + ". Refreshing progress...");
        refresh();
    }

    private void handleActionFailed(Throwable error) {
        submittingAction = false;
        selectedExecution = null;
        showError(error);
        refresh();
    }

    private void handleReadFailed(Throwable error) {
        loading = false;
        selectedExecution = null;
        clearDetails();
        showError(error);
        updateControlAvailability();

        if (requiresAssignmentRefresh(error)) {
            selectedCampaign = null;
            refresh();
        }
    }

    private boolean requiresAssignmentRefresh(Throwable error) {
        return error instanceof ApiException apiError
                && Set.of(403, 404, 409).contains(apiError.status());
    }

    private void showError(Throwable error) {
        messageLabel.setText(AssignedSimulationsPresentation.errorMessage(error));
    }

    private void updateControlAvailability() {
        boolean busy = closed || loading || submittingAction;
        refreshButton.setDisable(busy);
        assignmentsTableView.setDisable(busy);
        assignmentSearchField.setDisable(busy);
        statusFilterComboBox.setDisable(busy);
        startButton.setDisable(!canSubmitAction(CampaignAction.START));
        pauseButton.setDisable(!canSubmitAction(CampaignAction.PAUSE));
        resumeButton.setDisable(!canSubmitAction(CampaignAction.RESUME));
        completeButton.setDisable(!canSubmitAction(CampaignAction.COMPLETE));
        nextButton.setDisable(busy || selectedCampaign == null || !hasMoreParticipants);
    }

    private void clearDetails() {
        hasMoreParticipants = false;
        detailLabel.setText("Select an assigned campaign.");
        snapshotLabel.setText("");
        progressLabel.setText("");
        deliveryProgress.setProgress(0);
        participantsTableView.getItems().clear();
        pageLabel.setText("");
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        dispose(listRequest);
        dispose(detailRequest);
        dispose(pageRequest);
        dispose(actionRequest);
        dispose(clearRegistration);

        selectedCampaign = null;
        assignedCampaigns = List.of();
        selectedExecution = null;
        if (!initialized) return;
        clearDetails();
        assignmentsTableView.getItems().clear();
        assignmentSearchField.clear();
        statusFilterComboBox.getSelectionModel().clearSelection();
        assignmentCountLabel.setText("");
        organizationLabel.setText("");
        messageLabel.setText("");
        updateControlAvailability();
    }

    private static <T> void column(TableColumn<T, String> column, Function<T, String> value) {
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(value.apply(cell.getValue())));
    }

}
