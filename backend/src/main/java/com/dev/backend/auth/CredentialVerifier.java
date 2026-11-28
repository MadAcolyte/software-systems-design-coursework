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

    /** True only for an existing user whose stored hash matches the password. */
    public boolean matches(User user, char[] password) {
        // Hash even for a missing user, so the response time does not reveal which emails exist.
        boolean passwordMatches = passwords.verify(password, user == null ? dummyHash : user.getPasswordHash());
        return user != null && passwordMatches;
    }
}
