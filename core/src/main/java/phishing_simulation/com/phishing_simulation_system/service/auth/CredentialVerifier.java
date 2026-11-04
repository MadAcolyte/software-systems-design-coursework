package phishing_simulation.com.phishing_simulation_system.service.auth;

import phishing_simulation.com.phishing_simulation_system.domain.identity.AccountStatus;
import phishing_simulation.com.phishing_simulation_system.domain.identity.LoginResult;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;

import java.util.Objects;

/**
 * Stateless credential/account rules shared by local and HTTP authentication.
 */
public final class CredentialVerifier {
    private final PasswordHasher passwords;
    private final String dummyHash;

    public CredentialVerifier(PasswordHasher passwords) {
        this.passwords = Objects.requireNonNull(passwords);
        dummyHash = passwords.hash("dummy-password-not-for-login".toCharArray());
    }

    public LoginResult verify(User user, char[] password) {
        boolean matches = passwords.verify(password, user == null ? dummyHash : user.getPasswordHash());
        if (user == null || !matches) return LoginResult.INVALID_CREDENTIALS;
        if (user.getDeletedAt() != null || user.getAccountStatus() == AccountStatus.BLOCKED
                || user.getAccountStatus() == AccountStatus.DISABLED) return LoginResult.ACCOUNT_BLOCKED;
        if (!user.canLogin()) return LoginResult.EMAIL_NOT_VERIFIED;
        return LoginResult.SUCCESS;
    }
}
