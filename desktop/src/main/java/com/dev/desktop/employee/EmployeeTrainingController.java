package com.dev.desktop.employee;

import com.dev.desktop.BackgroundTask;
import com.dev.desktop.employee.EmployeeApiClient.TrainingAssignmentView;
import com.dev.desktop.employee.EmployeeApiClient.TrainingRatingView;
import com.dev.desktop.auth.AuthenticatedUser;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.manager.ManagerDates;
import com.dev.desktop.user.UserRole;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;

import java.awt.Desktop;
import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.Function;

/** The employee's trainings: review assigned material, mark it complete, and rate completed trainings. */
public class EmployeeTrainingController {
    @FXML private VBox employeeRoot;
    @FXML private Label trainingCount;
    @FXML private TableView<TrainingAssignmentView> assignmentsTable;
    @FXML private TableColumn<TrainingAssignmentView, String> titleColumn;
    @FXML private TableColumn<TrainingAssignmentView, String> statusColumn;
    @FXML private TableColumn<TrainingAssignmentView, String> assignedColumn;
    @FXML private TableColumn<TrainingAssignmentView, String> completedColumn;
    @FXML private Label detailTitle;
    @FXML private TextArea detailBody;
    @FXML private Button openMaterialButton;
    @FXML private Button acknowledgeButton;
    @FXML private VBox ratingBox;
    @FXML private ComboBox<Integer> scoreBox;
    @FXML private TextArea commentArea;
    @FXML private Button saveRatingButton;
    @FXML private Button deleteRatingButton;
    @FXML private Label message;

    private final EmployeeApiClient api;
    private LoginSession session;
    /** The loaded rating for the selected training, or null when it has none yet. */
    private TrainingRatingView loadedRating;

    public EmployeeTrainingController() {
        this(new EmployeeApiClient());
    }

    public EmployeeTrainingController(EmployeeApiClient api) {
        this.api = Objects.requireNonNull(api);
    }

    @FXML
    private void initialize() {
        showText(titleColumn, TrainingAssignmentView::title);
        showText(statusColumn, assignment -> assignment.completed() ? "Completed" : "Pending");
        showText(assignedColumn, assignment -> ManagerDates.format(assignment.assignedAt()));
        showText(completedColumn, assignment -> ManagerDates.format(assignment.completedAt()));

        scoreBox.getItems().setAll(1, 2, 3, 4, 5);
        assignmentsTable.getSelectionModel().selectedItemProperty()
                .addListener((observable, previous, selected) -> showDetails(selected));
        showDetails(null);
    }

    public void setSession(LoginSession session, AuthenticatedUser profile) {
        if (profile.role() != UserRole.EMPLOYEE) {
            throw new IllegalArgumentException("An employee profile is required");
        }
        this.session = Objects.requireNonNull(session);
        refresh();
    }

    @FXML
    private void refresh() {
        Long selectedId = selectedAssignmentId();
        runInBackground(() -> api.assignments(session), assignments -> {
            assignmentsTable.getItems().setAll(assignments);
            reselect(assignments, selectedId);
            trainingCount.setText(assignments.size() + " assigned trainings");
            message.setText(assignments.isEmpty() ? "No trainings are assigned to you yet." : "Trainings loaded.");
        });
    }

    @FXML
    private void markComplete() {
        TrainingAssignmentView assignment = selectedAssignment();
        if (assignment == null || assignment.completed()) {
            return;
        }
        runInBackground(() -> api.acknowledge(session, assignment.id()), acknowledged -> {
            message.setText("Training marked as completed. You can now rate it.");
            refresh();
        });
    }

    @FXML
    private void openMaterial() {
        TrainingAssignmentView assignment = selectedAssignment();
        if (assignment == null || !assignment.hasMaterialUrl()) {
            return;
        }
        openInBrowser(assignment.materialUrl());
        message.setText("Opening the material: " + assignment.materialUrl());
    }

    @FXML
    private void saveRating() {
        TrainingAssignmentView assignment = selectedAssignment();
        Integer score = scoreBox.getValue();
        if (assignment == null || !assignment.completed()) {
            return;
        }
        if (score == null) {
            message.setText("Select a score from 1 to 5 first.");
            return;
        }
        String comment = commentArea.getText();
        long trainingId = assignment.trainingId();
        boolean update = loadedRating != null;
        runInBackground(
                () -> update ? api.updateRating(session, trainingId, score, comment)
                        : api.createRating(session, trainingId, score, comment),
                saved -> {
                    loadedRating = saved;
                    applyRating(saved);
                    message.setText(update ? "Rating updated." : "Rating saved.");
                });
    }

    @FXML
    private void deleteRating() {
        TrainingAssignmentView assignment = selectedAssignment();
        if (assignment == null || loadedRating == null) {
            return;
        }
        long trainingId = assignment.trainingId();
        runInBackground(() -> {
            api.deleteRating(session, trainingId);
            return trainingId;
        }, deleted -> {
            loadedRating = null;
            applyRating(null);
            message.setText("Rating removed.");
        });
    }

    private void showDetails(TrainingAssignmentView assignment) {
        loadedRating = null;
        if (assignment == null) {
            detailTitle.setText("Select a training");
            detailBody.setText("");
            openMaterialButton.setDisable(true);
            acknowledgeButton.setDisable(true);
            setRatingEnabled(false);
            applyRating(null);
            return;
        }
        detailTitle.setText(assignment.title());
        detailBody.setText(describe(assignment));
        openMaterialButton.setDisable(!assignment.hasMaterialUrl());
        acknowledgeButton.setDisable(assignment.completed());
        setRatingEnabled(assignment.completed());
        applyRating(null);
        if (assignment.completed()) {
            loadRating(assignment.trainingId());
        }
    }

    /** A completed training may already be rated; load it so the form edits rather than duplicates. */
    private void loadRating(long trainingId) {
        runInBackground(() -> api.rating(session, trainingId), rating -> {
            if (isSelectedTraining(trainingId)) {
                loadedRating = rating;
                applyRating(rating);
            }
        });
    }

    private void applyRating(TrainingRatingView rating) {
        if (rating == null) {
            scoreBox.setValue(null);
            commentArea.clear();
            deleteRatingButton.setDisable(true);
            saveRatingButton.setText("Save rating");
            return;
        }
        scoreBox.setValue(rating.score());
        commentArea.setText(rating.comment() == null ? "" : rating.comment());
        deleteRatingButton.setDisable(false);
        saveRatingButton.setText("Update rating");
    }

    private void setRatingEnabled(boolean enabled) {
        ratingBox.setDisable(!enabled);
    }

    private static String describe(TrainingAssignmentView assignment) {
        StringBuilder text = new StringBuilder();
        if (assignment.description() != null && !assignment.description().isBlank()) {
            text.append(assignment.description()).append("\n\n");
        }
        if (assignment.learningContent() != null && !assignment.learningContent().isBlank()) {
            text.append(assignment.learningContent());
        }
        if (assignment.hasMaterialUrl()) {
            text.append("\n\nMaterial: ").append(assignment.materialUrl());
        }
        return text.toString().strip();
    }

    private void reselect(List<TrainingAssignmentView> assignments, Long assignmentId) {
        if (assignmentId == null) {
            return;
        }
        assignments.stream().filter(assignment -> assignment.id() == assignmentId).findFirst()
                .ifPresent(assignment -> assignmentsTable.getSelectionModel().select(assignment));
    }

    private boolean isSelectedTraining(long trainingId) {
        TrainingAssignmentView current = selectedAssignment();
        return current != null && current.trainingId() == trainingId;
    }

    private TrainingAssignmentView selectedAssignment() {
        return assignmentsTable.getSelectionModel().getSelectedItem();
    }

    private Long selectedAssignmentId() {
        TrainingAssignmentView selected = selectedAssignment();
        return selected == null ? null : selected.id();
    }

    /** Best-effort open in the system browser; the material URL is also shown for manual use. */
    private static void openInBrowser(String url) {
        Thread opener = new Thread(() -> {
            try {
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                    Desktop.getDesktop().browse(URI.create(url));
                }
            } catch (RuntimeException | java.io.IOException ignored) {
                // The message label always shows the URL so the employee can open it manually.
            }
        }, "open-training-material");
        opener.setDaemon(true);
        opener.start();
    }

    private <T> void runInBackground(Callable<T> operation, Consumer<T> success) {
        if (employeeRoot.isDisable()) {
            return;
        }
        employeeRoot.setDisable(true);
        message.setText("Working...");
        BackgroundTask.run("employee-api", operation, result -> {
            employeeRoot.setDisable(false);
            success.accept(result);
        }, text -> {
            employeeRoot.setDisable(false);
            message.setText(text);
        });
    }

    private static <S> void showText(TableColumn<S, String> column, Function<S, String> text) {
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(text.apply(cell.getValue())));
    }
}
