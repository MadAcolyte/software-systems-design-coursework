module phishing_simulation.com.phishing_simulation_system.desktop {
    requires javafx.controls;
    requires javafx.fxml;
    requires java.net.http;
    requires com.google.gson;
    exports phishing_simulation.com.phishing_simulation_system;
    opens phishing_simulation.com.phishing_simulation_system.desktop.client to com.google.gson;
    opens phishing_simulation.com.phishing_simulation_system.desktop.auth to javafx.fxml;
    opens phishing_simulation.com.phishing_simulation_system.desktop.shell to javafx.fxml;
    opens phishing_simulation.com.phishing_simulation_system.desktop.simulationassignments to javafx.fxml;
    opens phishing_simulation.com.phishing_simulation_system.desktop.assignedsimulations to javafx.fxml;
    opens phishing_simulation.com.phishing_simulation_system.desktop.results to javafx.fxml, com.google.gson;
    opens phishing_simulation.com.phishing_simulation_system.desktop.api to com.google.gson;
}
