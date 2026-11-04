package phishing_simulation.com.phishing_simulation_system.desktop.api;

public record SessionDto(User user, String csrfToken) {
    public record User(long userId, long organizationId, String organizationCode, String fullName, String role) {}
    @Override public String toString() {
        return "SessionDto[redacted]";
    }
}
