package com.dev.desktop;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.stage.Stage;

import java.io.IOException;

public class App extends Application {
    @Override
    public void start(Stage stage) throws IOException {
        FXMLLoader loader = new FXMLLoader(App.class.getResource("/view/auth/login-form.fxml"));
        stage.setScene(new Scene(loader.load()));
        stage.setTitle("Phishing Simulation - Login");
        stage.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
