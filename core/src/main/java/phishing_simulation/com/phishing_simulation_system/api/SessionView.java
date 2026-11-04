package phishing_simulation.com.phishing_simulation_system.api;

import phishing_simulation.com.phishing_simulation_system.service.auth.SessionIdentity;

public record SessionView(SessionIdentity user, String csrfToken) {
}
