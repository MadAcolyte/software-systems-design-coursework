package com.dev.desktop.app;

import com.dev.desktop.common.Theme;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

import java.io.IOException;

/** Shows the login form: when the application starts and after the user logs out. */
public final class LoginScreen {
    private static final String TITLE = App.WINDOW_TITLE + " - Login";

    private LoginScreen() {
    }

    /** Call on the JavaFX application thread. */
    public static void open(Stage stage) throws IOException {
        Parent root = FXMLLoader.load(LoginScreen.class.getResource(LoginFormController.VIEW));
        Scene scene = new Scene(root);
        Theme.applyTo(scene);
        stage.setScene(scene);
        stage.setTitle(TITLE);
        stage.sizeToScene();
        stage.centerOnScreen();
    }
}
