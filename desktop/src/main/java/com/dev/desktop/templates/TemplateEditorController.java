package com.dev.desktop.templates;

import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.common.BackgroundTask;
import com.dev.desktop.common.Theme;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Window;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Objects;

/** Modal create/update form for a single phishing template, with HTML import. */
public class TemplateEditorController {
    public static final String VIEW = "/view/templates/template-editor.fxml";

    private static final long MAX_HTML_BYTES = 2_000_000L;

    @FXML private VBox editorRoot;
    @FXML private VBox formFields;
    @FXML private TextField nameField;
    @FXML private ComboBox<Difficulty> difficultyComboBox;
    @FXML private TextField subjectField;
    @FXML private TextField landingField;
    @FXML private TextArea descriptionArea;
    @FXML private TextArea bodyHtmlArea;
    @FXML private Label editorMessage;

    private final BooleanProperty saving = new SimpleBooleanProperty();
    private TemplateApiClient api;
    private LoginSession session;
    /** Null when creating; set to the edited template's id when updating. */
    private Long templateId;

    @FXML
    private void initialize() {
        formFields.disableProperty().bind(saving);
        difficultyComboBox.getItems().setAll(Difficulty.values());
        difficultyComboBox.setValue(Difficulty.EASY);
    }

    public void configure(TemplateApiClient api, LoginSession session, PhishingTemplate existing) {
        this.api = Objects.requireNonNull(api);
        this.session = Objects.requireNonNull(session);
        if (existing != null) {
            templateId = existing.id();
            nameField.setText(existing.name());
            difficultyComboBox.setValue(existing.difficulty() == null ? Difficulty.EASY : existing.difficulty());
            subjectField.setText(nullToEmpty(existing.subject()));
            landingField.setText(nullToEmpty(existing.landingPageUrl()));
            descriptionArea.setText(nullToEmpty(existing.description()));
            bodyHtmlArea.setText(nullToEmpty(existing.bodyHtml()));
        }
    }

    public void show(Window owner, Runnable onSaved) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.initOwner(owner);
        Theme.applyTo(dialog);
        dialog.initModality(Modality.WINDOW_MODAL);
        dialog.setTitle(templateId == null ? "Create template" : "Update template");
        dialog.setResizable(true);
        dialog.getDialogPane().setContent(editorRoot);
        ButtonType saveType = new ButtonType(templateId == null ? "Save template" : "Save changes",
                ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().setAll(saveType, ButtonType.CANCEL);
        Button saveButton = (Button) dialog.getDialogPane().lookupButton(saveType);
        Button cancelButton = (Button) dialog.getDialogPane().lookupButton(ButtonType.CANCEL);
        saveButton.disableProperty().bind(saving);
        cancelButton.disableProperty().bind(saving);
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

    @FXML
    private void importHtml() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Import HTML template");
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("HTML files", "*.html", "*.htm"),
                new FileChooser.ExtensionFilter("All files", "*.*"));
        File file = chooser.showOpenDialog(editorRoot.getScene().getWindow());
        if (file == null) {
            return;
        }
        if (file.length() > MAX_HTML_BYTES) {
            editorMessage.setText("That HTML file is too large to import.");
            return;
        }
        try {
            bodyHtmlArea.setText(Files.readString(file.toPath()));
            if (nameField.getText().isBlank()) {
                nameField.setText(stripExtension(file.getName()));
            }
            editorMessage.setText("Imported HTML from " + file.getName() + ".");
        } catch (IOException exception) {
            editorMessage.setText("Could not read that HTML file.");
        }
    }

    private void save(Dialog<Void> dialog, Runnable onSaved) {
        if (saving.get()) {
            return;
        }
        String name = nameField.getText().trim();
        Difficulty difficulty = difficultyComboBox.getValue();
        String subject = subjectField.getText().trim();
        String bodyHtml = bodyHtmlArea.getText();
        if (name.isEmpty() || subject.isEmpty() || bodyHtml.isBlank() || difficulty == null) {
            editorMessage.setText("Name, subject, difficulty and email HTML are required.");
            return;
        }
        long id = templateId == null ? 0L : templateId;
        PhishingTemplate template = new PhishingTemplate(id, name, descriptionArea.getText().trim(), subject,
                bodyHtml, landingField.getText().trim(), difficulty);
        saving.set(true);
        editorMessage.setText("Saving...");
        BackgroundTask.run("engineer-template-save",
                () -> templateId == null ? api.createTemplate(session, template) : api.updateTemplate(session, template),
                saved -> {
                    saving.set(false);
                    onSaved.run();
                    dialog.close();
                }, text -> {
                    saving.set(false);
                    editorMessage.setText(text);
                });
    }

    private static String stripExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
