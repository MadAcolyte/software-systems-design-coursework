package com.dev.desktop.auth;

import java.time.Instant;

/** Backend-issued bearer credentials held only in application memory. */
public record LoginSession(String accessToken, Instant expiresAt) {
    @Override
    public String toString() {
        return "LoginSession[accessToken=<redacted>, expiresAt=" + expiresAt + "]";
    }
}
