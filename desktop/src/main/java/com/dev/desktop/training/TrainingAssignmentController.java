package com.dev.desktop.training;

import com.dev.desktop.auth.AuthenticatedUser;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.auth.UserRole;
import com.dev.desktop.common.BackgroundTask;
import com.dev.desktop.common.DisplayDates;
import com.dev.desktop.training.AnalystTrainingApiClient.EmployeeOption;
import com.dev.desktop.training.AnalystTrainingApiClient.TrainingView;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.Function;

/** The analyst creates trainings and assigns a selected training to employees in their organization. */
public class TrainingAssignmentController {
    public static final String VIEW = "/view/training/training-assignments.fxml";

    @FXML private VBox trainingRoot;
    @FXML private TextField trainingSearch;
    @FXML private Label trainingCount;
    @FXML private TableView<TrainingView> trainingsTable;
    @FXML private TableColumn<TrainingView, String> titleColumn;
    @FXML private TableColumn<TrainingView, String> createdColumn;
    @FXML private TextField employeeSearch;
    @FXML private ListView<EmployeeOption> availableEmployees;
    @FXML private ListView<EmployeeOption> selectedEmployees;
    @FXML private Label selectedCount;
    @FXML private Button assignButton;
    @FXML private Label message;

    private final AnalystTrainingApiClient api;
    private final ObservableList<EmployeeOption> employees = FXCollections.observableArrayList();
    private final FilteredList<EmployeeOption> available = new FilteredList<>(employees);
    private final ObservableList<EmployeeOption> selected = FXCollections.observableArrayList();
    private LoginSession session;

    public TrainingAssignmentController() {
        this(new AnalystTrainingApiClient());
    }

    public TrainingAssignmentController(AnalystTrainingApiClient api) {
        this.api = Objects.requireNonNull(api);
    }

    @FXML
    private void initialize() {
        showText(titleColumn, TrainingView::title);
        showText(createdColumn, training -> DisplayDates.format(training.createdAt()));

        availableEmployees.setItems(available);
        selectedEmployees.setItems(selected);
        availableEmployees.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        selectedEmployees.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        selectedCount.textProperty().bind(Bindings.size(selected).asString("%d employees selected"));

        employeeSearch.textProperty().addListener((observable, oldValue, newValue) -> filterEmployees());
        trainingsTable.getSelectionModel().selectedItemProperty()
                .addListener((observable, previous, selection) -> updateAssignButton());
        selected.addListener((javafx.collections.ListChangeListener<EmployeeOption>) change -> updateAssignButton());
        updateAssignButton();
    }

    public void setSession(LoginSession session, AuthenticatedUser profile) {
        if (profile.role() != UserRole.CYBERSECURITY_ANALYST) {
            throw new IllegalArgumentException("An analyst profile is required");
        }
        this.session = Objects.requireNonNull(session);
        // Load the trainings and the assignable employees together, in one background request.
        runInBackground(() -> new InitialData(api.trainings(session, null), api.employees(session)), data -> {
            employees.setAll(data.employees());
            filterEmployees();
            showTrainings(data.trainings(), null);
        });
    }

    @FXML
    private void refresh() {
        Long selectedId = selectedTrainingId();
        String query = trainingSearch.getText();
        runInBackground(() -> api.trainings(session, query), trainings -> showTrainings(trainings, selectedId));
    }

    private void showTrainings(List<TrainingView> trainings, Long selectedId) {
        trainingsTable.getItems().setAll(trainings);
        reselect(trainings, selectedId);
        trainingCount.setText(trainings.size() + " trainings");
        message.setText(trainings.isEmpty() ? "No trainings yet. Create one to assign it." : "Trainings loaded.");
    }

    @FXML
    private void createTraining() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource(TrainingEditorController.VIEW));
            loader.load();
            TrainingEditorController editor = loader.getController();
            editor.configure(api, session);
            editor.show(trainingRoot.getScene().getWindow(), created -> {
                message.setText("Training \"" + created.title() + "\" created.");
                refresh();
            });
        } catch (IOException exception) {
            message.setText("Could not open the training form. Please try again.");
        }
    }

    @FXML
    private void addEmployees() {
        selected.addAll(List.copyOf(availableEmployees.getSelectionModel().getSelectedItems()));
        filterEmployees();
    }

    @FXML
    private void removeEmployees() {
        selected.removeAll(List.copyOf(selectedEmployees.getSelectionModel().getSelectedItems()));
        filterEmployees();
    }

    @FXML
    private void assign() {
        TrainingView training = selectedTraining();
        if (training == null || selected.isEmpty()) {
            return;
        }
        List<Long> employeeIds = selected.stream().map(EmployeeOption::id).toList();
        runInBackground(() -> {
            api.assignEmployees(session, training.id(), employeeIds);
            return training;
        }, assigned -> {
            selected.clear();
            filterEmployees();
            message.setText("Assigned \"" + training.title() + "\" to " + employeeIds.size() + " employees.");
        });
    }

    private void filterEmployees() {
        String query = employeeSearch.getText().trim().toLowerCase(Locale.ROOT);
        available.setPredicate(employee -> selected.stream().noneMatch(chosen -> chosen.id() == employee.id())
                && employee.toString().toLowerCase(Locale.ROOT).contains(query));
    }

    private void updateAssignButton() {
        assignButton.setDisable(selectedTraining() == null || selected.isEmpty());
    }

    private void reselect(List<TrainingView> trainings, Long trainingId) {
        if (trainingId == null) {
            return;
        }
        trainings.stream().filter(training -> training.id() == trainingId).findFirst()
                .ifPresent(training -> trainingsTable.getSelectionModel().select(training));
    }

    private TrainingView selectedTraining() {
        return trainingsTable.getSelectionModel().getSelectedItem();
    }

    private Long selectedTrainingId() {
        TrainingView selectedTraining = selectedTraining();
        return selectedTraining == null ? null : selectedTraining.id();
    }

    private <T> void runInBackground(Callable<T> operation, Consumer<T> success) {
        if (trainingRoot.isDisable()) {
            return;
        }
        trainingRoot.setDisable(true);
        message.setText("Working...");
        BackgroundTask.run("analyst-training", operation, result -> {
            trainingRoot.setDisable(false);
            success.accept(result);
        }, text -> {
            trainingRoot.setDisable(false);
            message.setText(text);
        });
    }

    private static <S> void showText(TableColumn<S, String> column, Function<S, String> text) {
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(text.apply(cell.getValue())));
    }

    /** The two lists fetched together when the screen opens. */
    private record InitialData(List<TrainingView> trainings, List<EmployeeOption> employees) {}
}
