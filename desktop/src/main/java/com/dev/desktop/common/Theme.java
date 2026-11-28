package com.dev.desktop.common;

import javafx.scene.Scene;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogEvent;
import javafx.stage.Stage;

import java.util.Objects;

/** Applies the application look. Dialogs open in their own window, so they need it too. */
public final class Theme {
    private static final String STYLESHEET_RESOURCE = "/style/app.css";
    private static final String STYLESHEET = Objects.requireNonNull(
            Theme.class.getResource(STYLESHEET_RESOURCE),
            "Missing stylesheet " + STYLESHEET_RESOURCE).toExternalForm();

    private Theme() {
    }

    public static void applyTo(Scene scene) {
        scene.getStylesheets().add(STYLESHEET);
    }

    /** Call before the stage is shown; the title bar is coloured once its native window exists. */
    public static void applyTo(Stage stage) {
        stage.setOnShown(event -> WindowsTitleBar.applyAppColors(stage));
    }

    public static void applyTo(Dialog<?> dialog) {
        dialog.getDialogPane().getStylesheets().add(STYLESHEET);
        // An event handler, unlike setOnShown, leaves the dialogs' own focus handlers in place.
        dialog.addEventHandler(DialogEvent.DIALOG_SHOWN,
                event -> WindowsTitleBar.applyAppColors(dialog.getDialogPane().getScene().getWindow()));
    }
}
