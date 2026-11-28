package com.dev.desktop.training;

import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.common.BackgroundTask;
import com.dev.desktop.common.Theme;
import com.dev.desktop.training.AnalystTrainingApiClient.TrainingView;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Window;

import java.util.Objects;
import java.util.function.Consumer;

/** Modal form for creating a training. A title and either learning content or a material URL are required. */
public class TrainingEditorController {
    public static final String VIEW = "/view/training/training-editor.fxml";

    @FXML private VBox editorRoot;
    @FXML private VBox formFields;
    @FXML private TextField titleField;
    @FXML private TextArea descriptionArea;
    @FXML private TextArea contentArea;
    @FXML private TextField materialUrlField;
    @FXML private Label editorMessage;

    private final BooleanProperty saving = new SimpleBooleanProperty();
    private AnalystTrainingApiClient api;
    private LoginSession session;

    @FXML
    private void initialize() {
        formFields.disableProperty().bind(saving);
    }

    public void configure(AnalystTrainingApiClient api, LoginSession session) {
        this.api = Objects.requireNonNull(api);
        this.session = Objects.requireNonNull(session);
    }

    /** Shows a window-modal dialog without blocking the JavaFX event thread. */
    public void show(Window owner, Consumer<TrainingView> onSaved) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.initOwner(owner);
        Theme.applyTo(dialog);
        dialog.initModality(Modality.WINDOW_MODAL);
        dialog.setTitle("New training");
        dialog.setResizable(true);
        dialog.getDialogPane().setContent(editorRoot);
        ButtonType saveType = new ButtonType("Create training", ButtonBar.ButtonData.OK_DONE);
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
        dialog.setOnShown(event -> Platform.runLater(titleField::requestFocus));
        dialog.show();
    }

    private void save(Dialog<Void> dialog, Consumer<TrainingView> onSaved) {
        if (saving.get()) {
            return;
        }
        String title = titleField.getText().trim();
        String description = descriptionArea.getText().trim();
        String content = contentArea.getText().trim();
        String materialUrl = materialUrlField.getText().trim();
        if (title.isEmpty()) {
            editorMessage.setText("A training title is required.");
            return;
        }
        if (content.isEmpty() && materialUrl.isEmpty()) {
            editorMessage.setText("Provide learning content or a material URL.");
            return;
        }
        saving.set(true);
        editorMessage.setText("Creating training...");
        BackgroundTask.run("training-create",
                () -> api.createTraining(session, title, description, content, materialUrl),
                saved -> {
                    saving.set(false);
                    onSaved.accept(saved);
                    dialog.close();
                }, text -> {
                    saving.set(false);
                    editorMessage.setText(text);
                });
    }
}
