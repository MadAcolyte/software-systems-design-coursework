package phishing_simulation.com.phishing_simulation_system.api;

public record UserSummary(long id, String fullName, String email,
                          phishing_simulation.com.phishing_simulation_system.domain.identity.UserRole role) {
}
