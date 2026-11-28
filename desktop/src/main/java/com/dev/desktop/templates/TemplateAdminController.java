package com.dev.desktop.templates;

import com.dev.desktop.auth.AuthenticatedUser;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.auth.UserRole;
import com.dev.desktop.common.BackgroundTask;
import com.dev.desktop.common.Theme;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** Phishing template administration list; create/update happen in a modal with HTML import. */
public class TemplateAdminController {
    public static final String VIEW = "/view/templates/templates.fxml";
    private static final String EDITOR_OPEN_FAILED = "Could not open the form. Please try again.";

    private static final String ALL_DIFFICULTIES = "All difficulties";

    @FXML private VBox templatesRoot;
    @FXML private TextField templateSearch;
    @FXML private ComboBox<String> difficultyFilter;
    @FXML private Label templateCount;
    @FXML private TableView<PhishingTemplate> templatesTable;
    @FXML private TableColumn<PhishingTemplate, String> nameColumn;
    @FXML private TableColumn<PhishingTemplate, String> landingColumn;
    @FXML private TableColumn<PhishingTemplate, String> difficultyColumn;
    @FXML private Button editButton;
    @FXML private Button deleteButton;
    @FXML private Label message;

    private final TemplateApiClient api;
    private final ObservableList<PhishingTemplate> templates = FXCollections.observableArrayList();
    private final FilteredList<PhishingTemplate> visibleTemplates = new FilteredList<>(templates);
    private LoginSession session;

    public TemplateAdminController() {
        this(new TemplateApiClient());
    }

    public TemplateAdminController(TemplateApiClient api) {
        this.api = Objects.requireNonNull(api);
    }

    @FXML
    private void initialize() {
        nameColumn.setCellValueFactory(cell -> value(cell.getValue().name()));
        landingColumn.setCellValueFactory(cell -> value(nullToEmpty(cell.getValue().landingPageUrl())));
        difficultyColumn.setCellValueFactory(cell -> value(label(cell.getValue().difficulty())));
        templatesTable.setItems(visibleTemplates);

        difficultyFilter.getItems().add(ALL_DIFFICULTIES);
        for (Difficulty difficulty : Difficulty.values()) {
            difficultyFilter.getItems().add(difficulty.name());
        }
        difficultyFilter.setValue(ALL_DIFFICULTIES);

        templateSearch.textProperty().addListener((observable, oldValue, newValue) -> filterTemplates());
        difficultyFilter.valueProperty().addListener((observable, oldValue, newValue) -> filterTemplates());
        templatesTable.getSelectionModel().selectedItemProperty().addListener(
                (observable, oldValue, selected) -> updateActions());
        templatesTable.setRowFactory(table -> {
            TableRow<PhishingTemplate> row = new TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) {
                    openEditor(row.getItem());
                }
            });
            return row;
        });
        updateActions();
    }

    public void setSession(LoginSession session, AuthenticatedUser profile) {
        if (profile.role() != UserRole.CYBERSECURITY_ENGINEER) {
            throw new IllegalArgumentException("An engineer profile is required");
        }
        this.session = Objects.requireNonNull(session);
        refresh();
    }

    @FXML
    private void refresh() {
        runInBackground(() -> api.templates(session), loaded -> {
            templates.setAll(loaded);
            filterTemplates();
            message.setText("Templates loaded.");
        });
    }

    @FXML
    private void createTemplate() {
        openEditor(null);
    }

    @FXML
    private void editTemplate() {
        PhishingTemplate selected = templatesTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            message.setText("Select a template to edit.");
            return;
        }
        openEditor(selected);
    }

    private void openEditor(PhishingTemplate existing) {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource(TemplateEditorController.VIEW));
            loader.load();
            TemplateEditorController editor = loader.getController();
            editor.configure(api, session, existing);
            editor.show(templatesRoot.getScene().getWindow(), () -> {
                message.setText(existing == null ? "Template created." : "Template updated.");
                refresh();
            });
        } catch (IOException exception) {
            message.setText(EDITOR_OPEN_FAILED);
        }
    }

    @FXML
    private void deleteTemplate() {
        PhishingTemplate selected = templatesTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        Alert confirmation = new Alert(Alert.AlertType.CONFIRMATION,
                "Archive template \"" + selected.name() + "\"?\n"
                        + "It can no longer be used in new campaigns. Existing campaigns keep it.",
                ButtonType.CANCEL, ButtonType.OK);
        confirmation.initOwner(templatesRoot.getScene().getWindow());
        Theme.applyTo(confirmation);
        confirmation.setHeaderText("Archive template");
        if (confirmation.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
            return;
        }
        runInBackground(() -> {
            api.deleteTemplate(session, selected.id());
            return selected;
        }, archived -> {
            message.setText("Template archived.");
            refresh();
        });
    }

    private void filterTemplates() {
        String query = templateSearch.getText().trim().toLowerCase(Locale.ROOT);
        String difficulty = difficultyFilter.getValue();
        visibleTemplates.setPredicate(template -> {
            if (!ALL_DIFFICULTIES.equals(difficulty) && !label(template.difficulty()).equals(difficulty)) {
                return false;
            }
            String searchable = template.name() + " " + nullToEmpty(template.subject()) + " "
                    + nullToEmpty(template.landingPageUrl());
            return searchable.toLowerCase(Locale.ROOT).contains(query);
        });
        templateCount.setText(visibleTemplates.size() + " of " + templates.size() + " templates");
        updateActions();
    }

    private void updateActions() {
        boolean none = templatesTable.getSelectionModel().getSelectedItem() == null;
        editButton.setDisable(none);
        deleteButton.setDisable(none);
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static String label(Difficulty difficulty) {
        return difficulty == null ? "" : difficulty.name();
    }

    private <T> void runInBackground(Callable<T> operation, Consumer<T> success) {
        if (templatesRoot.isDisable()) {
            return;
        }
        templatesRoot.setDisable(true);
        message.setText("Working...");
        BackgroundTask.run("engineer-templates", operation, result -> {
            templatesRoot.setDisable(false);
            success.accept(result);
        }, text -> {
            templatesRoot.setDisable(false);
            message.setText(text);
        });
    }

    private ReadOnlyStringWrapper value(String text) {
        return new ReadOnlyStringWrapper(text);
    }
}
