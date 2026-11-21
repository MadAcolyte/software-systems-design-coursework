package com.dev.backend.auth;

import com.dev.backend.user.User;

import java.util.Objects;

public final class CredentialVerifier {
    private final PasswordHasher passwords;
    private final String dummyHash;

    public CredentialVerifier(PasswordHasher passwords) {
        this.passwords = Objects.requireNonNull(passwords);
        dummyHash = passwords.hash("dummy-password-not-for-login".toCharArray());
    }


    public LoginResult verify(User user, char[] password) {
        // Performing password hashing even for missing users to reduce timing differences.
        boolean matches = passwords.verify(password, user == null ? dummyHash : user.getPasswordHash());
        if (user == null || !matches) {
            return LoginResult.INVALID_CREDENTIALS;
        }
        return LoginResult.SUCCESS;
    }
}
