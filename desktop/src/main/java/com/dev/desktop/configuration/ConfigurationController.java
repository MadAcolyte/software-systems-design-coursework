package com.dev.desktop.configuration;

import com.dev.desktop.auth.AuthenticatedUser;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.auth.UserRole;
import com.dev.desktop.common.BackgroundTask;
import com.dev.desktop.common.BrowserLauncher;
import com.dev.desktop.common.Theme;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.util.Objects;

/** Gmail connection and Gemini AI configuration for the cybersecurity engineer. */
public class ConfigurationController {
    public static final String VIEW = "/view/configuration/configuration.fxml";

    @FXML private VBox configRoot;
    @FXML private Label senderStatusLabel;
    @FXML private Label reportsStatusLabel;
    @FXML private Button senderConnectButton;
    @FXML private Button senderDisconnectButton;
    @FXML private Button reportsConnectButton;
    @FXML private Button reportsDisconnectButton;
    @FXML private Label apiKeyStatusLabel;
    @FXML private TextField modelField;
    @FXML private Label baseUrlLabel;
    @FXML private Spinner<Integer> maxRepliesSpinner;
    @FXML private Spinner<Integer> maxAttemptsSpinner;
    @FXML private Label pollIntervalLabel;
    @FXML private Button saveAiButton;
    @FXML private Label message;

    private final ConfigurationApiClient api;
    private LoginSession session;

    public ConfigurationController() {
        this(new ConfigurationApiClient());
    }

    public ConfigurationController(ConfigurationApiClient api) {
        this.api = Objects.requireNonNull(api);
    }

    @FXML
    private void initialize() {
        maxRepliesSpinner.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(1, 50, 3));
        maxAttemptsSpinner.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(1, 50, 3));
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
        runInBackground(new ConfigTask<Snapshot>() {
            @Override
            Snapshot load() throws IOException, InterruptedException {
                GmailStatus gmail = api.gmailStatus(session);
                AiConfig ai = api.aiConfig(session);
                return new Snapshot(gmail, ai);
            }

            @Override
            void show(Snapshot snapshot) {
                showGmailStatus(snapshot.gmail());
                showAiConfig(snapshot.ai());
                message.setText("Configuration loaded.");
            }
        });
    }

    private void showGmailStatus(GmailStatus status) {
        senderStatusLabel.setText(status.sender() ? "Connected" : "Not connected");
        reportsStatusLabel.setText(status.reports() ? "Connected" : "Not connected");
        senderConnectButton.setDisable(status.sender());
        senderDisconnectButton.setDisable(!status.sender());
        reportsConnectButton.setDisable(status.reports());
        reportsDisconnectButton.setDisable(!status.reports());
    }

    private void showAiConfig(AiConfig config) {
        apiKeyStatusLabel.setText(config.geminiApiKeyConfigured()
                ? "Configured (set in the server environment)"
                : "Not configured — set GEMINI_API_KEY on the server");
        modelField.setText(config.geminiModel());
        baseUrlLabel.setText(config.geminiBaseUrl());
        maxRepliesSpinner.getValueFactory().setValue(config.maxReplies());
        maxAttemptsSpinner.getValueFactory().setValue(config.maxGenerationAttempts());
        pollIntervalLabel.setText(config.pollIntervalMs() + " ms");
    }

    @FXML
    private void connectSender() {
        connect(GmailPurpose.SENDER);
    }

    @FXML
    private void connectReports() {
        connect(GmailPurpose.REPORTS);
    }

    private void connect(GmailPurpose purpose) {
        runInBackground(new ConfigTask<String>() {
            @Override
            String load() throws IOException, InterruptedException {
                return api.gmailAuthorizationUrl(session, purpose);
            }

            @Override
            void show(String url) {
                BrowserLauncher.openInBackground(url);
                showAuthorizationUrl(purpose, url);
            }
        });
    }

    private void showAuthorizationUrl(GmailPurpose purpose, String url) {
        TextArea urlArea = new TextArea(url);
        urlArea.setEditable(false);
        urlArea.setWrapText(true);
        urlArea.setPrefRowCount(3);
        urlArea.selectAll();
        Alert dialog = new Alert(Alert.AlertType.INFORMATION);
        dialog.initOwner(configRoot.getScene().getWindow());
        Theme.applyTo(dialog);
        dialog.setTitle("Connect Gmail (" + purpose.name().toLowerCase(java.util.Locale.ROOT) + ")");
        dialog.setHeaderText("Finish signing in to Google in your browser, then click Refresh.");
        dialog.setContentText("If the browser did not open, copy this link:");
        dialog.getDialogPane().setExpandableContent(urlArea);
        dialog.getDialogPane().setExpanded(true);
        dialog.showAndWait();
        message.setText("Complete the Google sign-in, then Refresh to update the status.");
    }

    @FXML
    private void disconnectSender() {
        disconnect(GmailPurpose.SENDER, "sender");
    }

    @FXML
    private void disconnectReports() {
        disconnect(GmailPurpose.REPORTS, "reports");
    }

    private void disconnect(GmailPurpose purpose, String label) {
        Alert confirmation = new Alert(Alert.AlertType.CONFIRMATION,
                "Disconnect the " + label + " Gmail mailbox?", ButtonType.CANCEL, ButtonType.OK);
        confirmation.initOwner(configRoot.getScene().getWindow());
        Theme.applyTo(confirmation);
        confirmation.setHeaderText("Disconnect Gmail");
        if (confirmation.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
            return;
        }
        runInBackground(new ConfigTask<GmailStatus>() {
            @Override
            GmailStatus load() throws IOException, InterruptedException {
                api.gmailDisconnect(session, purpose);
                return api.gmailStatus(session);
            }

            @Override
            void show(GmailStatus status) {
                showGmailStatus(status);
                message.setText("Disconnected the " + label + " mailbox.");
            }
        });
    }

    @FXML
    private void saveAiConfig() {
        String model = modelField.getText().trim();
        if (model.isEmpty()) {
            message.setText("Enter a Gemini model.");
            return;
        }
        int maxReplies = commitValue(maxRepliesSpinner);
        int maxAttempts = commitValue(maxAttemptsSpinner);
        runInBackground(new ConfigTask<AiConfig>() {
            @Override
            AiConfig load() throws IOException, InterruptedException {
                return api.saveAiConfig(session, model, maxReplies, maxAttempts);
            }

            @Override
            void show(AiConfig saved) {
                showAiConfig(saved);
                message.setText("AI settings saved.");
            }
        });
    }

    private static int commitValue(Spinner<Integer> spinner) {
        try {
            spinner.commitValue();
        } catch (NumberFormatException invalidNumber) {
            spinner.getEditor().setText(String.valueOf(spinner.getValue()));
        }
        return spinner.getValue();
    }

    private <T> void runInBackground(ConfigTask<T> task) {
        if (configRoot.isDisable()) {
            return;
        }
        configRoot.setDisable(true);
        message.setText("Working...");
        BackgroundTask.run("engineer-config", task::load, task::succeeded, task::failed);
    }

    /** One server call: {@link #load()} runs on a background thread, {@link #show} on the JavaFX thread. */
    private abstract class ConfigTask<T> {
        abstract T load() throws IOException, InterruptedException;

        abstract void show(T result);

        final void succeeded(T result) {
            configRoot.setDisable(false);
            show(result);
        }

        final void failed(String errorMessage) {
            configRoot.setDisable(false);
            message.setText(errorMessage);
        }
    }

    private record Snapshot(GmailStatus gmail, AiConfig ai) {}
}
