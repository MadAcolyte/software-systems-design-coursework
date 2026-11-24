package com.dev.desktop;

import com.dev.desktop.auth.AuthenticatedUser;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.user.UserRole;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

import java.io.IOException;

/** Opens the main screen with the identity verified during login. */
public class MainFormNavigator {
    /** Call on the JavaFX application thread. */
    public void open(Stage stage, LoginSession session, AuthenticatedUser profile) throws IOException {
        FXMLLoader loader = new FXMLLoader(MainFormNavigator.class.getResource(Constants.MAIN_FORM_RESOURCE));
        Parent root = loader.load();
        MainFormController controller = loader.getController();
        controller.setSession(session, profile);

        Scene scene = new Scene(root);
        Theme.applyTo(scene);
        stage.setScene(scene);
        stage.setTitle(Constants.MAIN_WINDOW_TITLE + " - " + profile.role().displayName());
        stage.sizeToScene();
        stage.centerOnScreen();
    }
}
