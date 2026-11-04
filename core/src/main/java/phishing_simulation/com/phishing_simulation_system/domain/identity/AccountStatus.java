package phishing_simulation.com.phishing_simulation_system.domain.identity;

public enum AccountStatus {
    ACTIVE,
    BLOCKED,
    PENDING_VERIFICATION,
    DISABLED;

    public boolean allowsLogin() {
        return this == ACTIVE;
    }

}
