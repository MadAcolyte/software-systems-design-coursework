package com.dev.desktop.campaign.manager;

import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.auth.UserRole;
import com.dev.desktop.campaign.Campaign;
import com.dev.desktop.campaign.Person;
import com.dev.desktop.campaign.TemplateOption;
import com.dev.desktop.common.BackgroundTask;
import com.dev.desktop.common.Theme;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Window;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** Owns campaign form state and keeps the modal open until a save succeeds or the user cancels. */
public class CampaignEditorController {
    public static final String VIEW = "/view/campaign/campaign-editor.fxml";

    @FXML private VBox editorRoot;
    @FXML private VBox formFields;
    @FXML private TextField nameField;
    @FXML private ComboBox<TemplateOption> templateField;
    @FXML private ComboBox<Person> analystField;
    @FXML private TextField employeeSearch;
    @FXML private ListView<Person> availableEmployees;
    @FXML private ListView<Person> selectedEmployees;
    @FXML private Label targetCount;
    @FXML private Label editorMessage;

    private final ObservableList<Person> employees = FXCollections.observableArrayList();
    private final FilteredList<Person> available = new FilteredList<>(employees);
    private final ObservableList<Person> selected = FXCollections.observableArrayList();
    private ManagerCampaignApiClient api;
    private LoginSession session;
    private Long organizationId;
    private Long campaignId;
    private final BooleanProperty saving = new SimpleBooleanProperty();

    @FXML
    private void initialize() {
        formFields.disableProperty().bind(saving);
        targetCount.textProperty().bind(Bindings.size(selected).asString("%d employees selected"));
        availableEmployees.setItems(available);
        selectedEmployees.setItems(selected);
        availableEmployees.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        selectedEmployees.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        employeeSearch.textProperty().addListener((observable, oldValue, newValue) -> filterEmployees());
    }

    public void configure(ManagerCampaignApiClient api, LoginSession session, Long organizationId,
                          List<TemplateOption> templates, List<Person> people, Campaign campaign) {
        this.api = api;
        this.session = session;
        this.organizationId = organizationId;
        templateField.getItems().setAll(templates);
        analystField.getItems().setAll(people.stream()
                .filter(person -> person.role() == UserRole.CYBERSECURITY_ANALYST).toList());
        employees.setAll(people.stream().filter(person -> person.role() == UserRole.EMPLOYEE).toList());
        if (campaign != null) {
            campaignId = campaign.id();
            nameField.setText(campaign.name());
            templateField.setValue(templates.stream()
                    .filter(template -> template.id() == campaign.template().id()).findFirst().orElse(null));
            analystField.setValue(analystField.getItems().stream()
                    .filter(analyst -> analyst.id() == campaign.analyst().id()).findFirst().orElse(null));
            // Existing targets remain selected even if they are no longer in the current employee catalog.
            selected.setAll(campaign.targets());
        }
        filterEmployees();
        if (organizationId == null) {
            editorMessage.setText("Your profile has no organization. Ask an administrator before creating campaigns.");
        }
    }

    /** Shows a window-modal dialog without blocking the JavaFX event thread. */
    public void show(Window owner, Consumer<Campaign> onSaved) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.initOwner(owner);
        Theme.applyTo(dialog);
        dialog.initModality(Modality.WINDOW_MODAL);
        dialog.setTitle(campaignId == null ? "New assignment" : "Edit draft");
        dialog.setResizable(true);
        dialog.getDialogPane().setContent(editorRoot);
        ButtonType saveType = new ButtonType("Save assignment", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().setAll(saveType, ButtonType.CANCEL);
        Button saveButton = (Button) dialog.getDialogPane().lookupButton(saveType);
        Button cancelButton = (Button) dialog.getDialogPane().lookupButton(ButtonType.CANCEL);
        saveButton.disableProperty().bind(saving);
        cancelButton.disableProperty().bind(saving);
        // Consume the default action: validation errors and failed requests must not close the form.
        saveButton.addEventFilter(ActionEvent.ACTION, event -> {
            event.consume();
            save(dialog, onSaved);
        });
        dialog.setOnCloseRequest(event -> {
            if (saving.get()) {
                event.consume();
            }
        });
        dialog.setOnShown(event -> Platform.runLater(nameField::requestFocus));
        dialog.show();
    }

    private void save(Dialog<Void> dialog, Consumer<Campaign> onSaved) {
        if (saving.get()) {
            return;
        }
        String name = nameField.getText().trim();
        TemplateOption template = templateField.getValue();
        Person analyst = analystField.getValue();
        if (name.isEmpty() || template == null || analyst == null || organizationId == null) {
            editorMessage.setText("Enter a name, select a template and an analyst from your organization.");
            return;
        }
        List<Person> targets = List.copyOf(selected);
        saving.set(true);
        editorMessage.setText("Saving campaign...");
        BackgroundTask.run("campaign-save", () -> api.save(session, campaignId, name, template, analyst, targets),
                saved -> {
                    saving.set(false);
                    onSaved.accept(saved);
                    dialog.close();
                }, text -> {
                    saving.set(false);
                    editorMessage.setText(text + " Close the form and refresh the list before repeating this operation.");
                });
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

    private void filterEmployees() {
        String query = employeeSearch.getText().trim().toLowerCase(Locale.ROOT);
        available.setPredicate(person -> selected.stream().noneMatch(target -> target.id() == person.id())
                && person.toString().toLowerCase(Locale.ROOT).contains(query));
    }
}
