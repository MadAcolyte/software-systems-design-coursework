package com.dev.desktop.campaign.analyst;

import com.dev.desktop.auth.AuthenticatedUser;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.auth.UserRole;
import com.dev.desktop.campaign.Campaign;
import com.dev.desktop.campaign.analyst.AnalystCampaignApiClient.Delivery;
import com.dev.desktop.common.BackgroundTask;
import com.dev.desktop.common.DisplayDates;
import com.dev.desktop.common.Theme;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/** The assigned analyst runs campaigns and sends their emails; configuring them belongs to the manager. */
public class AnalystCampaignsController {
    public static final String VIEW = "/view/campaign/analyst-campaigns.fxml";

    @FXML private VBox analystRoot;
    @FXML private Label campaignCount;
    @FXML private TableView<Campaign> campaignsTable;
    @FXML private TableColumn<Campaign, String> nameColumn;
    @FXML private TableColumn<Campaign, String> templateColumn;
    @FXML private TableColumn<Campaign, String> statusColumn;
    @FXML private TableColumn<Campaign, String> targetCountColumn;
    @FXML private TableColumn<Campaign, String> createdColumn;
    @FXML private TableColumn<Campaign, String> completedColumn;
    @FXML private Button startButton;
    @FXML private Button pauseButton;
    @FXML private Button resumeButton;
    @FXML private Button completeButton;
    @FXML private TextField senderField;
    @FXML private Button sendButton;
    @FXML private TableView<Delivery> deliveriesTable;
    @FXML private TableColumn<Delivery, String> recipientColumn;
    @FXML private TableColumn<Delivery, String> deliveryStatusColumn;
    @FXML private TableColumn<Delivery, String> sentAtColumn;
    @FXML private Label message;

    private final AnalystCampaignApiClient api;
    private LoginSession session;

    public AnalystCampaignsController() {
        this(new AnalystCampaignApiClient());
    }

    public AnalystCampaignsController(AnalystCampaignApiClient api) {
        this.api = Objects.requireNonNull(api);
    }

    @FXML
    private void initialize() {
        showText(nameColumn, Campaign::name);
        showText(templateColumn, campaign -> campaign.template().name());
        showText(statusColumn, campaign -> campaign.status().name());
        showText(targetCountColumn, campaign -> Integer.toString(campaign.targets().size()));
        showText(createdColumn, campaign -> DisplayDates.format(campaign.createdAt()));
        showText(completedColumn, campaign -> DisplayDates.format(campaign.completedAt()));
        showText(recipientColumn, Delivery::recipient);
        showText(deliveryStatusColumn, delivery -> delivery.status().label());
        showText(sentAtColumn, delivery -> DisplayDates.format(delivery.sentAt()));

        campaignsTable.getSelectionModel().selectedItemProperty().addListener((observable, previous, campaign) -> {
            updateActions();
            refreshDeliveries();
        });
        updateActions();
    }

    public void setSession(LoginSession session, AuthenticatedUser profile) {
        if (profile.role() != UserRole.CYBERSECURITY_ANALYST) {
            throw new IllegalArgumentException("An analyst profile is required");
        }
        this.session = Objects.requireNonNull(session);
        refresh();
    }

    @FXML
    private void refresh() {
        reloadCampaigns("Campaigns loaded.");
    }

    @FXML
    private void startCampaign() {
        changeStatus(Campaign::startable, api::start, "Campaign started.");
    }

    @FXML
    private void pauseCampaign() {
        changeStatus(Campaign::pausable, api::pause, "Campaign paused.");
    }

    @FXML
    private void resumeCampaign() {
        changeStatus(Campaign::resumable, api::resume, "Campaign resumed.");
    }

    @FXML
    private void completeCampaign() {
        Campaign campaign = selectedCampaign();
        if (campaign == null || !confirm("Complete campaign",
                "Complete \"" + campaign.name() + "\"? A completed campaign cannot be started again.")) {
            return;
        }
        changeStatus(Campaign::completable, api::complete, "Campaign completed.");
    }

    @FXML
    private void sendEmails() {
        Campaign campaign = selectedCampaign();
        String sender = senderField.getText().trim();
        if (campaign == null || !campaign.acceptsEmails()) {
            return;
        }
        if (sender.isEmpty()) {
            message.setText("Enter the sender address first.");
            return;
        }
        if (!confirm("Send emails", "Send the phishing email to " + campaign.targets().size()
                + " employees from " + sender + "? Employees who were already emailed are skipped.")) {
            return;
        }

        runInBackground(() -> {
            api.sendEmails(session, campaign.id(), sender);
            return campaign;
        }, queued -> {
            message.setText("Emails queued. Refresh deliveries to follow their progress.");
            refreshDeliveries();
        }, message::setText);
    }

    /** Deliveries load without locking the screen; a late response for another campaign is discarded. */
    @FXML
    private void refreshDeliveries() {
        Campaign campaign = selectedCampaign();
        deliveriesTable.getItems().clear();
        if (campaign == null) {
            return;
        }
        BackgroundTask.run("analyst-deliveries", () -> api.deliveries(session, campaign.id()), deliveries -> {
            if (isSelected(campaign)) {
                deliveriesTable.getItems().setAll(deliveries);
            }
        }, text -> {
            if (isSelected(campaign)) {
                message.setText(text);
            }
        });
    }

    private void changeStatus(Predicate<Campaign> allowed, CampaignOperation operation, String doneMessage) {
        Campaign campaign = selectedCampaign();
        if (campaign == null || !allowed.test(campaign)) {
            return;
        }
        runInBackground(() -> {
            operation.run(session, campaign.id());
            return campaign;
        }, changed -> reloadCampaigns(doneMessage),
                text -> message.setText(text + " Refresh and check the campaign before repeating this operation."));
    }

    private void reloadCampaigns(String doneMessage) {
        Campaign selected = selectedCampaign();
        Long selectedId = selected == null ? null : selected.id();
        runInBackground(() -> api.assignedCampaigns(session), campaigns -> {
            campaignsTable.getItems().setAll(campaigns);
            reselect(campaigns, selectedId);
            campaignCount.setText(campaigns.size() + " assigned campaigns");
            message.setText(campaigns.isEmpty() ? "No campaigns are assigned to you." : doneMessage);
        }, message::setText);
    }

    private void reselect(List<Campaign> campaigns, Long campaignId) {
        if (campaignId == null) {
            return;
        }
        campaigns.stream().filter(campaign -> campaign.id() == campaignId).findFirst()
                .ifPresent(campaign -> campaignsTable.getSelectionModel().select(campaign));
    }

    private void updateActions() {
        Campaign campaign = selectedCampaign();
        startButton.setDisable(campaign == null || !campaign.startable());
        pauseButton.setDisable(campaign == null || !campaign.pausable());
        resumeButton.setDisable(campaign == null || !campaign.resumable());
        completeButton.setDisable(campaign == null || !campaign.completable());
        sendButton.setDisable(campaign == null || !campaign.acceptsEmails());
    }

    private boolean isSelected(Campaign campaign) {
        Campaign current = selectedCampaign();
        return current != null && current.id() == campaign.id();
    }

    private Campaign selectedCampaign() {
        return campaignsTable.getSelectionModel().getSelectedItem();
    }

    private boolean confirm(String header, String question) {
        Alert confirmation = new Alert(Alert.AlertType.CONFIRMATION, question, ButtonType.CANCEL, ButtonType.OK);
        confirmation.initOwner(analystRoot.getScene().getWindow());
        Theme.applyTo(confirmation);
        confirmation.setHeaderText(header);
        return confirmation.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    private <T> void runInBackground(Callable<T> operation, Consumer<T> success, Consumer<String> failure) {
        if (analystRoot.isDisable()) {
            return;
        }
        analystRoot.setDisable(true);
        message.setText("Working...");
        BackgroundTask.run("analyst-api", operation, result -> {
            analystRoot.setDisable(false);
            success.accept(result);
        }, text -> {
            analystRoot.setDisable(false);
            failure.accept(text);
        });
    }

    private static <S> void showText(TableColumn<S, String> column, Function<S, String> text) {
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(text.apply(cell.getValue())));
    }

    @FunctionalInterface
    private interface CampaignOperation {
        void run(LoginSession session, long campaignId) throws Exception;
    }
}
