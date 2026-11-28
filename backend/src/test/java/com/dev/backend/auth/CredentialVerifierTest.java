package com.dev.backend.auth;

import com.dev.backend.user.User;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;

class CredentialVerifierTest {
    private static final PasswordHasher PASSWORDS = new PasswordHasher();
    private static final CredentialVerifier VERIFIER = new CredentialVerifier(PASSWORDS);
    private static final String HASH = PASSWORDS.hash("correct-password".toCharArray());

    @Test
    void acceptsCorrectPasswordWithoutChangingInput() {
        char[] password = "correct-password".toCharArray();
        assertTrue(VERIFIER.matches(user(HASH), password));
        assertArrayEquals("correct-password".toCharArray(), password);
    }

    @Test
    void rejectsIncorrectAndInvalidPasswords() {
        User user = user(HASH);
        assertFalse(VERIFIER.matches(user, "wrong".toCharArray()));
        assertFalse(VERIFIER.matches(user, null));
        assertFalse(VERIFIER.matches(user, new char[0]));
        assertFalse(VERIFIER.matches(user, new char[1025]));
    }

    @Test
    void missingUserCannotLoginEvenWithDummyPassword() {
        assertFalse(VERIFIER.matches(null, "dummy-password-not-for-login".toCharArray()));
    }

    @Test
    void rejectsMissingOrMalformedStoredHash() {
        assertFalse(VERIFIER.matches(user(null), "password".toCharArray()));
        assertFalse(VERIFIER.matches(user("invalid"), "password".toCharArray()));
    }

    @Test
    void requiresPasswordHasher() {
        assertThrows(NullPointerException.class, () -> new CredentialVerifier(null));
    }

    @Test
    void passwordHashRemainsAbsentFromUserJson() {
        var json = JsonMapper.builder().build().valueToTree(user(HASH));
        assertFalse(json.has("passwordHash"));
    }

    private static User user(String hash) {
        return new User(1L, "Name", "Surname", "user@example.com", hash, null, null, null);
    }
}
