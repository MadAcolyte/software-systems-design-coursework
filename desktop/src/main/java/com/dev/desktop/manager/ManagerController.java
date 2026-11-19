package com.dev.desktop.manager;

import com.dev.desktop.Constants;
import com.dev.desktop.auth.AuthenticatedUser;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.manager.ManagerApiClient.Campaign;
import com.dev.desktop.manager.ManagerApiClient.TemplateOption;
import com.dev.desktop.manager.ManagerApiClient.Person;
import com.dev.desktop.user.UserRole;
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

/** Campaign configuration for managers; lifecycle operations belong to the analyst. */
public class ManagerController {
    @FXML private VBox managerRoot;
    @FXML private TextField campaignSearch;
    @FXML private ComboBox<String> statusFilter;
    @FXML private TableView<Campaign> campaignsTable;
    @FXML private TableColumn<Campaign, String> nameColumn;
    @FXML private TableColumn<Campaign, String> templateColumn;
    @FXML private TableColumn<Campaign, String> analystColumn;
    @FXML private TableColumn<Campaign, String> statusColumn;
    @FXML private TableColumn<Campaign, String> targetCountColumn;
    @FXML private TableColumn<Campaign, String> createdColumn;
    @FXML private TableColumn<Campaign, String> completedColumn;
    @FXML private Label campaignCount;
    @FXML private Button editButton;
    @FXML private Button deleteButton;
    @FXML private Label message;

    private final ManagerApiClient api;
    private final ObservableList<Campaign> campaigns = FXCollections.observableArrayList();
    private final FilteredList<Campaign> visibleCampaigns = new FilteredList<>(campaigns);
    private List<TemplateOption> templates = List.of();
    private List<Person> people = List.of();
    private LoginSession session;
    private AuthenticatedUser profile;

    public ManagerController() {
        this(new ManagerApiClient());
    }

    public ManagerController(ManagerApiClient api) {
        this.api = Objects.requireNonNull(api);
    }

    @FXML
    private void initialize() {
        nameColumn.setCellValueFactory(cell -> value(cell.getValue().name()));
        templateColumn.setCellValueFactory(cell -> value(cell.getValue().template().name()));
        analystColumn.setCellValueFactory(cell -> value(cell.getValue().analyst().toString()));
        statusColumn.setCellValueFactory(cell -> value(cell.getValue().status().name()));
        targetCountColumn.setCellValueFactory(cell -> value(Integer.toString(cell.getValue().targets().size())));
        createdColumn.setCellValueFactory(cell -> value(ManagerDates.format(cell.getValue().createdAt())));
        completedColumn.setCellValueFactory(cell -> value(ManagerDates.format(cell.getValue().completedAt())));
        campaignsTable.setItems(visibleCampaigns);
        statusFilter.getItems().add("All statuses");
        for (ManagerApiClient.Status status : ManagerApiClient.Status.values()) {
            statusFilter.getItems().add(status.name());
        }
        statusFilter.setValue("All statuses");
        campaignSearch.textProperty().addListener((observable, oldValue, newValue) -> filterCampaigns());
        statusFilter.valueProperty().addListener((observable, oldValue, newValue) -> filterCampaigns());
        campaignsTable.getSelectionModel().selectedItemProperty().addListener(
                (observable, oldValue, newValue) -> updateActions());
        updateActions();
    }

    public void setSession(LoginSession session, AuthenticatedUser profile) {
        if (profile.role() != UserRole.CYBERSECURITY_MANAGER) {
            throw new IllegalArgumentException("A manager profile is required");
        }
        this.session = Objects.requireNonNull(session);
        this.profile = profile;
        refresh();
    }

    @FXML
    private void refresh() {
        Campaign selected = selectedCampaign();
        Long selectedId = selected == null ? null : selected.id();
        runInBackground(() -> new CampaignData(api.campaigns(session), api.templates(session),
                api.people(session)), data -> {
            campaigns.setAll(data.campaigns());
            templates = data.templates();
            people = data.people();
            if (selectedId != null) {
                campaigns.stream().filter(campaign -> campaign.id() == selectedId).findFirst()
                        .ifPresent(campaign -> campaignsTable.getSelectionModel().select(campaign));
            }
            filterCampaigns();
            message.setText("Campaigns loaded.");
        }, message::setText);
    }

    @FXML
    private void newCampaign() {
        openEditor(null);
    }

    @FXML
    private void editCampaign() {
        Campaign campaign = selectedCampaign();
        if (campaign != null && campaign.editable()) {
            openEditor(campaign);
        }
    }

    private void openEditor(Campaign campaign) {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource(Constants.CAMPAIGN_EDITOR_RESOURCE));
            loader.load();
            CampaignEditorController editor = loader.getController();
            editor.configure(api, session, profile.organizationId(), templates, people, campaign);
            editor.show(managerRoot.getScene().getWindow(), saved -> {
                campaigns.removeIf(item -> item.id() == saved.id());
                campaigns.add(saved);
                filterCampaigns();
                campaignsTable.getSelectionModel().select(saved);
                message.setText("Campaign saved.");
            });
        } catch (IOException exception) {
            message.setText(Constants.CAMPAIGN_EDITOR_OPEN_FAILED);
        }
    }

    @FXML
    private void viewCampaign() {
        Campaign campaign = selectedCampaign();
        if (campaign == null) {
            message.setText("Select a campaign first.");
        } else if (campaign.editable()) {
            openEditor(campaign);
        } else {
            message.setText("This campaign is read-only. Open Results to view its summary.");
        }
    }

    @FXML
    private void deleteCampaign() {
        Campaign campaign = selectedCampaign();
        if (campaign == null || !campaign.deletable()) {
            return;
        }
        Alert confirmation = new Alert(Alert.AlertType.CONFIRMATION,
                "Delete campaign \"" + campaign.name() + "\"?", ButtonType.CANCEL, ButtonType.OK);
        confirmation.initOwner(managerRoot.getScene().getWindow());
        confirmation.setHeaderText("Delete campaign");
        if (confirmation.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
            return;
        }
        runInBackground(() -> {
            api.delete(session, campaign.id());
            return campaign;
        }, deleted -> {
            campaigns.removeIf(item -> item.id() == deleted.id());
            filterCampaigns();
            message.setText("Campaign deleted.");
        }, text -> message.setText(text + " Refresh and check the list before repeating this operation."));
    }

    private void filterCampaigns() {
        String query = campaignSearch.getText().trim().toLowerCase(Locale.ROOT);
        String status = statusFilter.getValue();
        visibleCampaigns.setPredicate(campaign -> {
            if (!"All statuses".equals(status) && !campaign.status().name().equals(status)) {
                return false;
            }
            String searchableText = campaign.name() + " " + campaign.template().name() + " " + campaign.analyst();
            return searchableText.toLowerCase(Locale.ROOT).contains(query);
        });
        campaignCount.setText(visibleCampaigns.size() + " of " + campaigns.size() + " campaigns");
        updateActions();
    }

    private void updateActions() {
        Campaign campaign = selectedCampaign();
        editButton.setDisable(campaign == null || !campaign.editable());
        deleteButton.setDisable(campaign == null || !campaign.deletable());
    }

    private Campaign selectedCampaign() {
        return campaignsTable.getSelectionModel().getSelectedItem();
    }

    private <T> void runInBackground(Callable<T> operation, Consumer<T> success, Consumer<String> failure) {
        if (managerRoot.isDisable()) {
            return;
        }
        managerRoot.setDisable(true);
        message.setText("Working...");
        ManagerRequest.run("manager-api", operation, result -> {
            managerRoot.setDisable(false);
            success.accept(result);
        }, text -> {
            managerRoot.setDisable(false);
            failure.accept(text);
        });
    }

    private ReadOnlyStringWrapper value(String text) {
        return new ReadOnlyStringWrapper(text);
    }

    private record CampaignData(List<Campaign> campaigns, List<TemplateOption> templates, List<Person> people) {}
}
