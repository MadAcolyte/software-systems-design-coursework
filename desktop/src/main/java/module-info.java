module com.dev.desktop {
    requires javafx.controls;
    requires javafx.fxml;
    requires java.net.http;
    requires java.desktop;
    requires com.fasterxml.jackson.core;
    requires com.fasterxml.jackson.databind;
    requires com.sun.jna;
    requires com.sun.jna.platform;

    opens com.dev.desktop to javafx.fxml;
    opens com.dev.desktop.auth to javafx.fxml;
    opens com.dev.desktop.manager to javafx.fxml;
    opens com.dev.desktop.analyst to javafx.fxml;
    opens com.dev.desktop.employee to javafx.fxml;
    opens com.dev.desktop.engineer to javafx.fxml, com.fasterxml.jackson.databind;
    exports com.dev.desktop;
    exports com.dev.desktop.auth;
    exports com.dev.desktop.user;
}
