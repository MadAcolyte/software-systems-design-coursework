package phishing_simulation.com.phishing_simulation_system;

import phishing_simulation.com.phishing_simulation_system.desktop.client.HttpDesktopClientFactory;
import phishing_simulation.com.phishing_simulation_system.desktop.client.DesktopSession;
import phishing_simulation.com.phishing_simulation_system.desktop.shell.ShellController;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import phishing_simulation.com.phishing_simulation_system.fxcontrollers.common.ViewLoader;
public final class App extends Application {
    private DesktopSession session;
    @Override public void start(Stage stage) throws Exception {
        session = new DesktopSession(HttpDesktopClientFactory::configured, Platform::runLater);
        StackPane root = new StackPane();
        ViewLoader.show(root,"/mvp/shell.fxml",ShellController.class,
                () -> new ShellController(session));
        stage.setScene(new Scene(root,1280,800));
        stage.setMinWidth(800);
        stage.setMinHeight(600);
        stage.setTitle("Phishing Simulation System");
        stage.show();
    }
    @Override public void stop() {
        if (session != null) session.close();
    }
    public static void main(String[] args) {
        launch(args);
    }
}
