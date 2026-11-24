package com.dev.desktop.engineer;

import com.dev.desktop.BackgroundTask;
import com.dev.desktop.Theme;
import com.dev.desktop.auth.AuthenticatedUser;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.engineer.EngineerApiClient.GmailPurpose;
import com.dev.desktop.user.UserRole;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;

import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** Gmail connection and Gemini AI configuration for the cybersecurity engineer. */
public class EngineerConfigController {
    @FXML private VBox configRoot;
    @FXML private Label senderStatusLabel;
    @FXML private Label reportsStatusLabel;
    @FXML private Button senderConnectButton;
    @FXML private Button senderDisconnectButton;
    @FXML private Button reportsConnectButton;
    @FXML private Button reportsDisconnectButton;
    @FXML private Label apiKeyStatusLabel;
    @FXML private TextField modelField;
    @FXML private TextField baseUrlField;
    @FXML private Spinner<Integer> maxRepliesSpinner;
    @FXML private Spinner<Integer> maxAttemptsSpinner;
    @FXML private Spinner<Integer> pollIntervalSpinner;
    @FXML private Button saveAiButton;
    @FXML private Label message;

    private final EngineerApiClient api;
    private LoginSession session;

    public EngineerConfigController() {
        this(new EngineerApiClient());
    }

    public EngineerConfigController(EngineerApiClient api) {
        this.api = Objects.requireNonNull(api);
    }

    @FXML
    private void initialize() {
        maxRepliesSpinner.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(1, 50, 3));
        maxAttemptsSpinner.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(1, 50, 3));
        pollIntervalSpinner.setValueFactory(
                new SpinnerValueFactory.IntegerSpinnerValueFactory(1_000, 3_600_000, 30_000, 1_000));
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
        runInBackground(() -> new Snapshot(api.gmailStatus(session), api.aiConfig(session)), snapshot -> {
            showGmailStatus(snapshot.gmail());
            showAiConfig(snapshot.ai());
            message.setText("Configuration loaded.");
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
        baseUrlField.setText(config.geminiBaseUrl());
        maxRepliesSpinner.getValueFactory().setValue(config.maxReplies());
        maxAttemptsSpinner.getValueFactory().setValue(config.maxGenerationAttempts());
        pollIntervalSpinner.getValueFactory().setValue((int) Math.min(config.pollIntervalMs(), 3_600_000L));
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
        runInBackground(() -> api.gmailAuthorizationUrl(session, purpose), url -> {
            BrowserLauncher.openInBackground(url);
            showAuthorizationUrl(purpose, url);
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
        runInBackground(() -> {
            api.gmailDisconnect(session, purpose);
            return api.gmailStatus(session);
        }, status -> {
            showGmailStatus(status);
            message.setText("Disconnected the " + label + " mailbox.");
        });
    }

    @FXML
    private void saveAiConfig() {
        String model = modelField.getText().trim();
        String baseUrl = baseUrlField.getText().trim();
        if (model.isEmpty()) {
            message.setText("Enter a Gemini model.");
            return;
        }
        if (!baseUrl.startsWith("http://") && !baseUrl.startsWith("https://")) {
            message.setText("Enter a base URL starting with http:// or https://.");
            return;
        }
        int maxReplies = commitValue(maxRepliesSpinner);
        int maxAttempts = commitValue(maxAttemptsSpinner);
        int pollInterval = commitValue(pollIntervalSpinner);
        runInBackground(() -> api.saveAiConfig(session, model, baseUrl, maxReplies, maxAttempts, pollInterval),
                saved -> {
                    showAiConfig(saved);
                    message.setText("AI settings saved.");
                });
    }

    /** Commits typed text in an editable spinner before reading its value. */
    private static int commitValue(Spinner<Integer> spinner) {
        SpinnerValueFactory<Integer> factory = spinner.getValueFactory();
        try {
            factory.setValue(factory.getConverter().fromString(spinner.getEditor().getText()));
        } catch (RuntimeException ignored) {
            // Keep the last valid value when the text cannot be parsed.
        }
        return spinner.getValue();
    }

    private <T> void runInBackground(Callable<T> operation, Consumer<T> success) {
        if (configRoot.isDisable()) {
            return;
        }
        configRoot.setDisable(true);
        message.setText("Working...");
        BackgroundTask.run("engineer-config", operation, result -> {
            configRoot.setDisable(false);
            success.accept(result);
        }, text -> {
            configRoot.setDisable(false);
            message.setText(text);
        });
    }

    private record Snapshot(GmailStatus gmail, AiConfig ai) {}
}
