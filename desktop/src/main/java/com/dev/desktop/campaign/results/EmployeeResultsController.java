package com.dev.desktop.campaign.results;

import com.dev.desktop.auth.AuthenticatedUser;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.auth.UserRole;
import com.dev.desktop.campaign.results.EmployeeResultsApiClient.SimulationResultView;
import com.dev.desktop.common.BackgroundTask;
import com.dev.desktop.common.DisplayDates;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;

import java.util.Objects;
import java.util.function.Function;

/** Read-only list of the employee's own simulation results. */
public class EmployeeResultsController {
    public static final String VIEW = "/view/campaign/employee-results.fxml";

    @FXML private VBox resultsRoot;
    @FXML private Label resultCount;
    @FXML private TableView<SimulationResultView> resultsTable;
    @FXML private TableColumn<SimulationResultView, String> campaignColumn;
    @FXML private TableColumn<SimulationResultView, String> receivedColumn;
    @FXML private TableColumn<SimulationResultView, String> outcomeColumn;
    @FXML private TableColumn<SimulationResultView, String> decidedColumn;
    @FXML private Label message;

    private final EmployeeResultsApiClient api;
    private LoginSession session;

    public EmployeeResultsController() {
        this(new EmployeeResultsApiClient());
    }

    public EmployeeResultsController(EmployeeResultsApiClient api) {
        this.api = Objects.requireNonNull(api);
    }

    @FXML
    private void initialize() {
        showText(campaignColumn, SimulationResultView::campaignName);
        showText(receivedColumn, result -> DisplayDates.format(result.sentAt()));
        showText(outcomeColumn, SimulationResultView::outcomeLabel);
        showText(decidedColumn, result -> DisplayDates.format(result.decidedAt()));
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
        if (resultsRoot.isDisable()) {
            return;
        }
        resultsRoot.setDisable(true);
        message.setText("Working...");
        BackgroundTask.run("employee-results", () -> api.results(session), results -> {
            resultsRoot.setDisable(false);
            resultsTable.getItems().setAll(results);
            resultCount.setText(results.size() + " simulation results");
            message.setText(results.isEmpty() ? "You have no simulation results yet." : "Results loaded.");
        }, text -> {
            resultsRoot.setDisable(false);
            message.setText(text);
        });
    }

    private static <S> void showText(TableColumn<S, String> column, Function<S, String> text) {
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(text.apply(cell.getValue())));
    }
}
