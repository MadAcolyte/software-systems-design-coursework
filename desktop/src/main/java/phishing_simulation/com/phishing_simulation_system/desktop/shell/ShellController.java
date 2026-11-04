package phishing_simulation.com.phishing_simulation_system.desktop.shell;

import phishing_simulation.com.phishing_simulation_system.desktop.client.DesktopSession;
import phishing_simulation.com.phishing_simulation_system.desktop.auth.LoginForm;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.StackPane;
import phishing_simulation.com.phishing_simulation_system.fxcontrollers.common.ViewLoader;
import java.io.IOException;
public final class ShellController {
    private final DesktopSession session;
    @FXML private Label status;
    @FXML private ProgressIndicator busy;
    @FXML private StackPane content;
    private LoginForm login;
    private MainForm main;
    private phishing_simulation.com.phishing_simulation_system.desktop.api.SessionDto.User displayedUser;
    public ShellController(DesktopSession session) { this.session = session; }
    @FXML private void initialize() {
        session.onClear(() -> {
            if (login != null) login.clear();
            if (main != null) main.clear();
            content.getChildren().clear();
            displayedUser = null;
            login = null;
            main = null;
        });
        session.listen(this::render);
    }
    private void render(DesktopSession.State state) {
        status.setText(state.message());
        busy.setVisible(state.busy());
        busy.setManaged(state.busy());
        try {
            if (state.user() == null && login == null) {
                login = new LoginForm(session);
                main = null;
                ViewLoader.show(content, "/mvp/login-form.fxml", LoginForm.class, () -> login);
            } else if (state.user() != null && displayedUser != state.user()) {
                if (login != null) login.clear();
                login = null;
                main = new MainForm(session, state.user());
                displayedUser = state.user();
                ViewLoader.show(content, "/mvp/main-form.fxml", MainForm.class, () -> main);
            }
            if (login != null) login.setBusy(state.busy());
        } catch (IOException | RuntimeException e) {
            phishing_simulation.com.phishing_simulation_system.desktop.common.ScreenLifecycle.loadFailed("shell content", e);
            if (main != null) main.clear();
            if (login != null) login.clear();
            main = null;
            login = null;
            displayedUser = null;
            content.getChildren().clear();
            status.setText("The desktop view could not be loaded. Please restart the application.");
        }
    }
}
