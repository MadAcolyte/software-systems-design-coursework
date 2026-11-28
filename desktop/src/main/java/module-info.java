module com.dev.desktop {
    requires javafx.controls;
    requires javafx.fxml;
    requires java.net.http;
    requires java.desktop;
    requires com.fasterxml.jackson.core;
    requires com.fasterxml.jackson.databind;
    requires com.sun.jna;
    requires com.sun.jna.platform;

    // FXML creates the controllers; Jackson reads the engineer's records (users, templates, AI settings).
    opens com.dev.desktop.app to javafx.fxml;
    opens com.dev.desktop.campaign.manager to javafx.fxml;
    opens com.dev.desktop.campaign.analyst to javafx.fxml;
    opens com.dev.desktop.campaign.results to javafx.fxml;
    opens com.dev.desktop.training to javafx.fxml;
    opens com.dev.desktop.users to javafx.fxml, com.fasterxml.jackson.databind;
    opens com.dev.desktop.templates to javafx.fxml, com.fasterxml.jackson.databind;
    opens com.dev.desktop.configuration to javafx.fxml, com.fasterxml.jackson.databind;
    exports com.dev.desktop.app;
    exports com.dev.desktop.auth;
}
