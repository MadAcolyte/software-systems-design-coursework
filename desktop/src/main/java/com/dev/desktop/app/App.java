package com.dev.desktop.app;

import com.dev.desktop.common.Theme;
import javafx.application.Application;
import javafx.stage.Stage;

import java.io.IOException;

public class App extends Application {
    static final String WINDOW_TITLE = "Phishing Simulation";

    @Override
    public void start(Stage stage) throws IOException {
        LoginScreen.open(stage);
        // The main form and later logins reuse this stage, so its title bar keeps these colors.
        Theme.applyTo(stage);
        stage.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
