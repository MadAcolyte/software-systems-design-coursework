package phishing_simulation.com.phishing_simulation_system.api;

/**
 * Desktop-to-backend login contract. Never log or serialize this request back to a client.
 */
public record SessionLogin(String organizationCode, String email, String password) {
    @Override
    public String toString() {
        return "SessionLogin[redacted]";
    }
}
