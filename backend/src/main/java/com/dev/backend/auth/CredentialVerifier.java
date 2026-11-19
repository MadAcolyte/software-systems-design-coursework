package com.dev.backend.auth;

import com.dev.backend.user.User;

import java.util.Objects;

/**
 * Stateless password verification shared by local and HTTP authentication.
 */
public final class CredentialVerifier {
    private final PasswordHasher passwords;
    private final String dummyHash;

    public CredentialVerifier(PasswordHasher passwords) {
        this.passwords = Objects.requireNonNull(passwords);
        dummyHash = passwords.hash("dummy-password-not-for-login".toCharArray());
    }

    /**
     * A missing user or invalid password returns INVALID_CREDENTIALS.
     * The caller remains responsible for clearing the supplied password array.
     */
    public LoginResult verify(User user, char[] password) {
        // Perform password hashing even for missing users to reduce timing differences.
        boolean matches = passwords.verify(password, user == null ? dummyHash : user.getPasswordHash());
        if (user == null || !matches) {
            return LoginResult.INVALID_CREDENTIALS;
        }
        return LoginResult.SUCCESS;
    }
}
