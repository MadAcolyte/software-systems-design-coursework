package phishing_simulation.com.phishing_simulation_system.domain.identity;

public enum LoginResult {
    SUCCESS,
    INVALID_CREDENTIALS,
    ACCOUNT_BLOCKED,
    EMAIL_NOT_VERIFIED;

    // Retained as a domain operation for integrations that are not wired into the UI yet.
    @SuppressWarnings("unused")
    public  static LoginResult fromAccountStatus(AccountStatus status) {
        if (status == null) {
            throw new IllegalArgumentException("Account status cannot be null");
        }

        return switch (status) {
            case ACTIVE -> SUCCESS;
            case PENDING_VERIFICATION -> EMAIL_NOT_VERIFIED;
            case BLOCKED, DISABLED -> ACCOUNT_BLOCKED;
        };
    }

}
