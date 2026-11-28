package com.dev.desktop.users;

import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.auth.UserRole;
import com.dev.desktop.common.BackgroundTask;
import com.dev.desktop.common.Theme;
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

/** Modal create/update form for a single user. Password and role are set only when creating. */
public class UserEditorController {
    public static final String VIEW = "/view/users/user-editor.fxml";

    @FXML private VBox editorRoot;
    @FXML private VBox formFields;
    @FXML private Label subtitle;
    @FXML private TextField nameField;
    @FXML private TextField surnameField;
    @FXML private TextField emailField;
    @FXML private VBox credentialsBox;
    @FXML private PasswordField passwordField;
    @FXML private ComboBox<UserRole> roleComboBox;
    @FXML private Label editorMessage;

    private final BooleanProperty saving = new SimpleBooleanProperty();
    private UserApiClient api;
    private LoginSession session;
    /** Null when creating; set to the edited user's id when updating. */
    private Long userId;
    private UserRole existingRole;
    private int engineerCount;

    @FXML
    private void initialize() {
        formFields.disableProperty().bind(saving);
        roleComboBox.getItems().setAll(UserRole.values());
    }

    /** {@code engineerCount} is how many engineers the organization has, used to guard the last one. */
    public void configure(UserApiClient api, LoginSession session, ManagedUser existing, int engineerCount) {
        this.api = Objects.requireNonNull(api);
        this.session = Objects.requireNonNull(session);
        this.engineerCount = engineerCount;
        if (existing != null) {
            userId = existing.id();
            existingRole = existing.role();
            subtitle.setText("Update the account details. Leave the password blank to keep the current one.");
            nameField.setText(existing.name());
            surnameField.setText(existing.surname());
            emailField.setText(existing.email());
            roleComboBox.setValue(existing.role());
            passwordField.setPromptText("New password — leave blank to keep");
        }
    }

    /** Shows a window-modal dialog without blocking the JavaFX event thread. */
    public void show(Window owner, Runnable onSaved) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.initOwner(owner);
        Theme.applyTo(dialog);
        dialog.initModality(Modality.WINDOW_MODAL);
        dialog.setTitle(userId == null ? "Create user" : "Update user");
        dialog.setResizable(true);
        dialog.getDialogPane().setContent(editorRoot);
        ButtonType saveType = new ButtonType(userId == null ? "Save user" : "Save changes",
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

    private void save(Dialog<Void> dialog, Runnable onSaved) {
        if (saving.get()) {
            return;
        }
        String name = nameField.getText().trim();
        String surname = surnameField.getText().trim();
        String email = emailField.getText().trim();
        if (userId == null) {
            createUser(dialog, onSaved, name, surname, email);
        } else {
            updateUser(dialog, onSaved, name, surname, email);
        }
    }

    private void createUser(Dialog<Void> dialog, Runnable onSaved, String name, String surname, String email) {
        String password = passwordField.getText();
        UserRole role = roleComboBox.getValue();
        if (name.isEmpty() || surname.isEmpty() || email.isEmpty() || password.isEmpty() || role == null) {
            editorMessage.setText("Name, surname, email, password and role are required.");
            return;
        }
        runSave(dialog, onSaved, () -> api.createUser(session, name, surname, email, password, role));
    }

    private void updateUser(Dialog<Void> dialog, Runnable onSaved, String name, String surname, String email) {
        if (name.isEmpty() || surname.isEmpty() || email.isEmpty()) {
            editorMessage.setText("Name, surname and email are required.");
            return;
        }
        UserRole role = roleComboBox.getValue();
        if (role == null) {
            editorMessage.setText("Select a role.");
            return;
        }
        if (existingRole == UserRole.CYBERSECURITY_ENGINEER && role != UserRole.CYBERSECURITY_ENGINEER
                && engineerCount <= 1) {
            editorMessage.setText("The organization must keep at least one engineer.");
            return;
        }
        String password = passwordField.getText();
        String newPassword = password == null || password.isBlank() ? null : password;
        runSave(dialog, onSaved, () -> api.updateUser(session, userId, name, surname, email, role, newPassword));
    }

    private void runSave(Dialog<Void> dialog, Runnable onSaved, java.util.concurrent.Callable<?> operation) {
        saving.set(true);
        editorMessage.setText("Saving...");
        BackgroundTask.run("engineer-user-save", operation, saved -> {
            saving.set(false);
            onSaved.run();
            dialog.close();
        }, text -> {
            saving.set(false);
            editorMessage.setText(text);
        });
    }
}
