package com.dev.desktop.manager;

import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.manager.ManagerApiClient.Campaign;
import com.dev.desktop.manager.ManagerApiClient.Person;
import javafx.fxml.FXML;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.util.StringConverter;

import java.util.stream.Collectors;

public class ManagerResultsController {
    @FXML private BorderPane resultsRoot;
    @FXML private ComboBox<Campaign> campaignFilterComboBox;
    @FXML private Label targetedValueLabel;
    @FXML private Label summaryLabel;
    @FXML private Label messageLabel;

    private final ManagerApiClient api = new ManagerApiClient();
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
        campaignFilterComboBox.valueProperty().addListener((observable, previous, campaign) -> showSummary(campaign));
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
        ManagerRequest.run("manager-results", () -> api.campaigns(session), campaigns -> {
            campaignFilterComboBox.getItems().setAll(campaigns);
            campaignFilterComboBox.setValue(selected == null ? null : campaigns.stream()
                    .filter(campaign -> campaign.id() == selected.id()).findFirst().orElse(null));
            messageLabel.setText(campaigns.isEmpty() ? "No campaigns available." : "");
            resultsRoot.setDisable(false);
        }, text -> {
            messageLabel.setText(text);
            resultsRoot.setDisable(false);
        });
    }

    private void showSummary(Campaign campaign) {
        if (campaign == null) {
            targetedValueLabel.setText("-");
            summaryLabel.setText("");
            return;
        }
        targetedValueLabel.setText(Integer.toString(campaign.targets().size()));
        String participants = campaign.targets().stream().map(Person::toString).collect(Collectors.joining("\n"));
        summaryLabel.setText("Status: " + campaign.status()
                + "\nTemplate: " + campaign.template().name()
                + "\nAnalyst: " + campaign.analyst()
                + "\nCreated: " + ManagerDates.format(campaign.createdAt())
                + "\nCompleted: " + ManagerDates.format(campaign.completedAt())
                + "\nEmployees: " + campaign.targets().size()
                + (participants.isEmpty() ? "" : "\n\n" + participants));
    }
}
