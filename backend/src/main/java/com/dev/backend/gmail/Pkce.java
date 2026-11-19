package com.dev.backend.gmail;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

/** PKCE (RFC 7636): proves that the callback comes from the same flow that started the authorization. */
final class Pkce {
    static final String CHALLENGE_METHOD = "S256";
    private static final SecureRandom RANDOM = new SecureRandom();

    private Pkce() {
    }

    /** A new secret verifier; it stays on the server and is sent to Google only with the code exchange. */
    static String newVerifier() {
        return randomUrlSafeToken();
    }

    /** The public SHA-256 challenge for a verifier, sent with the authorization URL. */
    static String challengeFor(String verifier) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable");
        }
    }

    static String randomUrlSafeToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
