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
        assertEquals(LoginResult.SUCCESS, VERIFIER.verify(user(HASH), password));
        assertArrayEquals("correct-password".toCharArray(), password);
    }

    @Test
    void rejectsIncorrectAndInvalidPasswords() {
        User user = user(HASH);
        assertEquals(LoginResult.INVALID_CREDENTIALS, VERIFIER.verify(user, "wrong".toCharArray()));
        assertEquals(LoginResult.INVALID_CREDENTIALS, VERIFIER.verify(user, null));
        assertEquals(LoginResult.INVALID_CREDENTIALS, VERIFIER.verify(user, new char[0]));
        assertEquals(LoginResult.INVALID_CREDENTIALS, VERIFIER.verify(user, new char[1025]));
    }

    @Test
    void missingUserCannotLoginEvenWithDummyPassword() {
        assertEquals(LoginResult.INVALID_CREDENTIALS,
                VERIFIER.verify(null, "dummy-password-not-for-login".toCharArray()));
    }

    @Test
    void rejectsMissingOrMalformedStoredHash() {
        assertEquals(LoginResult.INVALID_CREDENTIALS, VERIFIER.verify(user(null), "password".toCharArray()));
        assertEquals(LoginResult.INVALID_CREDENTIALS, VERIFIER.verify(user("invalid"), "password".toCharArray()));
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
