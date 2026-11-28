package com.dev.desktop.campaign.results;

import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.campaign.Campaign;
import com.dev.desktop.campaign.CampaignSummary;
import com.dev.desktop.campaign.CampaignSummary.DeliveryStatus;
import com.dev.desktop.campaign.CampaignSummary.Outcome;
import com.dev.desktop.campaign.CampaignSummary.ParticipantResult;
import com.dev.desktop.common.BackgroundTask;
import com.dev.desktop.common.DisplayDates;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.util.StringConverter;

import java.util.Arrays;
import java.util.function.Function;

/** Results screen for managers and analysts; the backend decides which campaigns each of them may see. */
public class CampaignResultsController {
    public static final String VIEW = "/view/campaign/campaign-results.fxml";
    private static final String NO_VALUE = "-";

    @FXML private BorderPane resultsRoot;
    @FXML private ComboBox<Campaign> campaignFilterComboBox;
    @FXML private Label targetedValueLabel;
    @FXML private Label successfulValueLabel;
    @FXML private Label failedValueLabel;
    @FXML private Label noResponseValueLabel;
    @FXML private PieChart outcomePieChart;
    @FXML private BarChart<String, Number> activityBarChart;
    @FXML private Label summaryLabel;
    @FXML private TableView<ParticipantResult> participantsTable;
    @FXML private TableColumn<ParticipantResult, String> employeeColumn;
    @FXML private TableColumn<ParticipantResult, String> outcomeColumn;
    @FXML private TableColumn<ParticipantResult, String> stateColumn;
    @FXML private TableColumn<ParticipantResult, String> sentColumn;
    @FXML private Label messageLabel;

    private final CampaignResultsApiClient api = new CampaignResultsApiClient();
    private LoginSession session;

    @FXML
    private void initialize() {
        campaignFilterComboBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(Campaign campaign) {
                return campaign == null ? "" : campaign.name();
            }

            @Override
            public Campaign fromString(String text) {
                throw new UnsupportedOperationException("Campaign selection is read-only");
            }
        });
        showText(employeeColumn, ParticipantResult::employee);
        showText(outcomeColumn, result -> result.outcome().label());
        showText(stateColumn, result -> result.state().label());
        showText(sentColumn, result -> DisplayDates.format(result.sentAt()));
        campaignFilterComboBox.valueProperty().addListener((observable, previous, campaign) -> showCampaign(campaign));
    }

    public void setSession(LoginSession session) {
        this.session = session;
        refresh();
    }

    @FXML
    private void refresh() {
        Campaign selected = campaignFilterComboBox.getValue();
        resultsRoot.setDisable(true);
        messageLabel.setText("Loading campaigns...");
        BackgroundTask.run("manager-results", () -> api.campaigns(session), campaigns -> {
            messageLabel.setText(campaigns.isEmpty() ? "No campaigns available." : "");
            campaignFilterComboBox.getItems().setAll(campaigns);
            campaignFilterComboBox.setValue(selected == null ? null : campaigns.stream()
                    .filter(campaign -> campaign.id() == selected.id()).findFirst().orElse(null));
            resultsRoot.setDisable(false);
        }, text -> {
            messageLabel.setText(text);
            resultsRoot.setDisable(false);
        });
    }

    private void showCampaign(Campaign campaign) {
        clearStatistics();
        if (campaign == null) {
            return;
        }
        summaryLabel.setText("Status: " + campaign.status()
                + "\nTemplate: " + campaign.template().name()
                + "\nAnalyst: " + campaign.analyst()
                + "\nCreated: " + DisplayDates.format(campaign.createdAt())
                + "\nCompleted: " + DisplayDates.format(campaign.completedAt()));
        messageLabel.setText("Loading results...");
        BackgroundTask.run("manager-summary", () -> api.summary(session, campaign.id()), summary -> {
            if (isSelected(campaign)) {
                showStatistics(summary);
                messageLabel.setText("");
            }
        }, text -> {
            if (isSelected(campaign)) {
                messageLabel.setText(text);
            }
        });
    }

    /** A slow response for a campaign the manager has since left must not overwrite the current one. */
    private boolean isSelected(Campaign campaign) {
        Campaign current = campaignFilterComboBox.getValue();
        return current != null && current.id() == campaign.id();
    }

    private void showStatistics(CampaignSummary summary) {
        targetedValueLabel.setText(Integer.toString(summary.targeted()));
        successfulValueLabel.setText(Integer.toString(summary.count(Outcome.SUCCESSFUL_DETECTION)));
        failedValueLabel.setText(Integer.toString(summary.count(Outcome.FAILED)));
        noResponseValueLabel.setText(Integer.toString(summary.count(Outcome.UNDETERMINED)));

        outcomePieChart.setData(FXCollections.observableArrayList(Arrays.stream(Outcome.values())
                .map(outcome -> new PieChart.Data(outcome.label(), summary.count(outcome))).toList()));

        XYChart.Series<String, Number> deliveries = new XYChart.Series<>();
        for (DeliveryStatus status : DeliveryStatus.values()) {
            deliveries.getData().add(new XYChart.Data<>(status.label(), summary.count(status)));
        }
        activityBarChart.getData().setAll(deliveries);

        participantsTable.getItems().setAll(summary.participants());
    }

    private void clearStatistics() {
        for (Label value : new Label[]{targetedValueLabel, successfulValueLabel, failedValueLabel, noResponseValueLabel}) {
            value.setText(NO_VALUE);
        }
        outcomePieChart.getData().clear();
        activityBarChart.getData().clear();
        participantsTable.getItems().clear();
        summaryLabel.setText("");
    }

    private static void showText(TableColumn<ParticipantResult, String> column,
                                 Function<ParticipantResult, String> text) {
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(text.apply(cell.getValue())));
    }
}
