package com.dev.backend.gmail;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;

/**
 * A Gmail authorization an engineer started and Google has not yet called back for. It is stored
 * in the database rather than in memory, so the callback may reach any backend instance.
 */
@Entity
@Table(name = "gmail_pending_authorizations")
class PendingAuthorization {
    @Id
    @GeneratedValue
    private Long id;

    @Column(nullable = false, unique = true, length = 64, updatable = false)
    private String state;

    @Column(nullable = false, updatable = false)
    private Long userId;

    @Column(nullable = false, updatable = false)
    private Long organizationId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private GmailConnectionPurpose purpose;

    /** PKCE verifier; useless without the one-time code Google sends only to the redirect URI. */
    @Column(nullable = false, length = 128, updatable = false)
    private String verifier;

    @Column(nullable = false, updatable = false)
    private Instant expiresAt;

    protected PendingAuthorization() {
    }

    PendingAuthorization(String state, Long userId, Long organizationId, GmailConnectionPurpose purpose,
                         String verifier, Instant expiresAt) {
        this.state = Objects.requireNonNull(state, "State is required");
        this.userId = Objects.requireNonNull(userId, "User ID is required");
        this.organizationId = Objects.requireNonNull(organizationId, "Organization ID is required");
        this.purpose = Objects.requireNonNull(purpose, "Purpose is required");
        this.verifier = Objects.requireNonNull(verifier, "Verifier is required");
        this.expiresAt = Objects.requireNonNull(expiresAt, "Expiry is required");
    }

    String getState() {
        return state;
    }

    Long getUserId() {
        return userId;
    }

    Long getOrganizationId() {
        return organizationId;
    }

    GmailConnectionPurpose getPurpose() {
        return purpose;
    }

    String getVerifier() {
        return verifier;
    }

    boolean isExpiredAt(Instant time) {
        return !time.isBefore(expiresAt);
    }

    @Override
    public String toString() {
        return "PendingAuthorization[redacted]";
    }
}
