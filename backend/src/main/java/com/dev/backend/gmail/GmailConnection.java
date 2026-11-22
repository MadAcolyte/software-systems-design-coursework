package com.dev.backend.gmail;

import com.dev.backend.organization.Organization;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Getter;

import java.time.Instant;
import java.util.Objects;

@Entity
@Table(name = "gmail_connections", uniqueConstraints = @UniqueConstraint(
        name = "uq_gmail_connection_org_purpose", columnNames = {"organization_id", "purpose"}))
@Getter
public class GmailConnection {
    @Id
    @GeneratedValue
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false, updatable = false)
    private Organization organization;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private GmailConnectionPurpose purpose;
    @JsonIgnore
    @Lob
    @Column(nullable = false)
    private String encryptedRefreshToken;
    @Column(nullable = false, length = 2048)
    private String grantedScopes;
    @Column(nullable = false, updatable = false)
    private Instant connectedAt;

    protected GmailConnection() {
    }

    /** Legacy sender connection. */
    public GmailConnection(Organization organization, String encryptedRefreshToken, String grantedScopes) {
        this(organization, GmailConnectionPurpose.SENDER, encryptedRefreshToken, grantedScopes);
    }

    public GmailConnection(Organization organization, GmailConnectionPurpose purpose,
                           String encryptedRefreshToken, String grantedScopes) {
        this.organization = Objects.requireNonNull(organization, "Organization is required");
        this.purpose = Objects.requireNonNull(purpose, "Purpose is required");

        if (encryptedRefreshToken == null || encryptedRefreshToken.isBlank()) {
            throw new IllegalArgumentException("Encrypted refresh token is required");
        }
        if (grantedScopes == null || grantedScopes.isBlank()) {
            throw new IllegalArgumentException("Granted scopes are required");
        }

        this.encryptedRefreshToken = encryptedRefreshToken;
        this.grantedScopes = grantedScopes;
        this.connectedAt = Instant.now();
    }
}