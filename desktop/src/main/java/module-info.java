module com.dev.desktop {
    requires javafx.controls;
    requires javafx.fxml;
    requires java.net.http;
    requires com.fasterxml.jackson.core;
    requires com.fasterxml.jackson.databind;

    opens com.dev.desktop to javafx.fxml;
    opens com.dev.desktop.auth to javafx.fxml;
    opens com.dev.desktop.manager to javafx.fxml;
    opens com.dev.desktop.analyst to javafx.fxml;
    exports com.dev.desktop;
    exports com.dev.desktop.auth;
    exports com.dev.desktop.user;
}
