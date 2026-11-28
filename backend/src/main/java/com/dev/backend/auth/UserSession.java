package com.dev.backend.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;

/**
 * A signed-in session stored in the database, so any backend process can authenticate a request
 * without remembering earlier requests. Only the SHA-256 hash of the bearer token is kept: a leaked
 * table cannot be replayed as tokens.
 */
@Entity
@Table(name = "user_sessions")
class UserSession {
    @Id
    @GeneratedValue
    private Long id;

    @Column(nullable = false, unique = true, length = 64, updatable = false)
    private String tokenHash;

    @Column(nullable = false, updatable = false)
    private Long userId;

    @Column(nullable = false, updatable = false)
    private Instant expiresAt;

    protected UserSession() {
    }

    UserSession(String tokenHash, Long userId, Instant expiresAt) {
        this.tokenHash = Objects.requireNonNull(tokenHash, "Token hash is required");
        this.userId = Objects.requireNonNull(userId, "User ID is required");
        this.expiresAt = Objects.requireNonNull(expiresAt, "Expiry is required");
    }

    String getTokenHash() {
        return tokenHash;
    }

    Long getUserId() {
        return userId;
    }

    boolean isExpiredAt(Instant now) {
        return !expiresAt.isAfter(now);
    }
}
