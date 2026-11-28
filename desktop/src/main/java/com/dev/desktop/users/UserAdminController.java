package com.dev.desktop.users;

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
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** User administration list for the cybersecurity engineer; create/update happen in a modal. */
public class UserAdminController {
    public static final String VIEW = "/view/users/users.fxml";
    private static final String EDITOR_OPEN_FAILED = "Could not open the form. Please try again.";

    private static final String ALL_ROLES = "All roles";

    @FXML private VBox usersRoot;
    @FXML private TextField userSearch;
    @FXML private ComboBox<String> roleFilter;
    @FXML private Label userCount;
    @FXML private TableView<ManagedUser> usersTable;
    @FXML private TableColumn<ManagedUser, String> nameColumn;
    @FXML private TableColumn<ManagedUser, String> emailColumn;
    @FXML private TableColumn<ManagedUser, String> roleColumn;
    @FXML private Button editButton;
    @FXML private Button deleteButton;
    @FXML private Label message;

    private final UserApiClient api;
    private final ObservableList<ManagedUser> users = FXCollections.observableArrayList();
    private final FilteredList<ManagedUser> visibleUsers = new FilteredList<>(users);
    private LoginSession session;

    public UserAdminController() {
        this(new UserApiClient());
    }

    public UserAdminController(UserApiClient api) {
        this.api = Objects.requireNonNull(api);
    }

    @FXML
    private void initialize() {
        nameColumn.setCellValueFactory(cell -> value(cell.getValue().fullName()));
        emailColumn.setCellValueFactory(cell -> value(cell.getValue().email()));
        roleColumn.setCellValueFactory(cell -> value(label(cell.getValue().role())));
        usersTable.setItems(visibleUsers);

        roleFilter.getItems().add(ALL_ROLES);
        for (UserRole role : UserRole.values()) {
            roleFilter.getItems().add(role.name());
        }
        roleFilter.setValue(ALL_ROLES);

        userSearch.textProperty().addListener((observable, oldValue, newValue) -> filterUsers());
        roleFilter.valueProperty().addListener((observable, oldValue, newValue) -> filterUsers());
        usersTable.getSelectionModel().selectedItemProperty().addListener(
                (observable, oldValue, selected) -> updateActions());
        usersTable.setRowFactory(table -> {
            TableRow<ManagedUser> row = new TableRow<>();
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
        runInBackground(() -> api.users(session), loaded -> {
            users.setAll(loaded);
            filterUsers();
            message.setText("Users loaded.");
        });
    }

    @FXML
    private void createUser() {
        openEditor(null);
    }

    @FXML
    private void editUser() {
        ManagedUser selected = usersTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            message.setText("Select a user to edit.");
            return;
        }
        openEditor(selected);
    }

    private void openEditor(ManagedUser existing) {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource(UserEditorController.VIEW));
            loader.load();
            UserEditorController editor = loader.getController();
            int engineerCount = (int) users.stream()
                    .filter(user -> user.role() == UserRole.CYBERSECURITY_ENGINEER).count();
            editor.configure(api, session, existing, engineerCount);
            editor.show(usersRoot.getScene().getWindow(), () -> {
                message.setText(existing == null ? "User created." : "User updated.");
                refresh();
            });
        } catch (IOException exception) {
            message.setText(EDITOR_OPEN_FAILED);
        }
    }

    @FXML
    private void deleteUser() {
        ManagedUser selected = usersTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        Alert confirmation = new Alert(Alert.AlertType.CONFIRMATION,
                "Deactivate user \"" + selected.fullName() + "\" (" + selected.email() + ")?\n"
                        + "They will no longer be able to sign in. Their campaign and training history is kept.",
                ButtonType.CANCEL, ButtonType.OK);
        confirmation.initOwner(usersRoot.getScene().getWindow());
        Theme.applyTo(confirmation);
        confirmation.setHeaderText("Deactivate user");
        if (confirmation.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
            return;
        }
        runInBackground(() -> {
            api.deleteUser(session, selected.id());
            return selected;
        }, deactivated -> {
            message.setText("User deactivated.");
            refresh();
        });
    }

    private void filterUsers() {
        String query = userSearch.getText().trim().toLowerCase(Locale.ROOT);
        String role = roleFilter.getValue();
        visibleUsers.setPredicate(user -> {
            if (!ALL_ROLES.equals(role) && !user.role().name().equals(role)) {
                return false;
            }
            return (user.fullName() + " " + user.email()).toLowerCase(Locale.ROOT).contains(query);
        });
        userCount.setText(visibleUsers.size() + " of " + users.size() + " users");
        updateActions();
    }

    private void updateActions() {
        boolean none = usersTable.getSelectionModel().getSelectedItem() == null;
        editButton.setDisable(none);
        deleteButton.setDisable(none);
    }

    private static String label(UserRole role) {
        return role == null ? "" : role.name().replace('_', ' ');
    }

    private <T> void runInBackground(Callable<T> operation, Consumer<T> success) {
        if (usersRoot.isDisable()) {
            return;
        }
        usersRoot.setDisable(true);
        message.setText("Working...");
        BackgroundTask.run("engineer-users", operation, result -> {
            usersRoot.setDisable(false);
            success.accept(result);
        }, text -> {
            usersRoot.setDisable(false);
            message.setText(text);
        });
    }

    private ReadOnlyStringWrapper value(String text) {
        return new ReadOnlyStringWrapper(text);
    }
}
