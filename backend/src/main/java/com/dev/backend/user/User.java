package com.dev.backend.user;

import com.dev.backend.error.PermissionDeniedException;
import com.dev.backend.organization.Organization;
import com.dev.backend.persistence.SequenceOrAssignedId;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name = "users")
@Getter
public class User {
    @Id
    @SequenceOrAssignedId(sequenceName = "users_seq")
    private Long id;
    @Setter
    private String name;
    @Setter
    private String surname;
    @Setter
    private String email;
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @Setter
    private String passwordHash;
    @Setter
    private Instant lastLoginAt;
    private Instant createdAt;
    @Setter
    @Enumerated(EnumType.STRING)
    private UserRole role;
    @ManyToOne
    @JoinColumn(name = "organization_id")
    private Organization organization;
    /**
     * When the user was deactivated; empty while active. A nullable timestamp rather than a boolean, so
     * rows that existed before this column was added stay active.
     */
    private Instant deactivatedAt;

    public boolean isActive() {
        return deactivatedAt == null;
    }

    /**
     * Ends the user's access while keeping the row, because campaigns, results and trainings refer to it
     * and must stay available as evidence.
     */
    public void deactivate(Instant now) {
        if (isActive()) {
            deactivatedAt = now;
        }
    }

    public Long requireOrganizationId() {
        if (organization == null || organization.getId() == null) {
            throw new PermissionDeniedException("Organization membership is required");
        }
        return organization.getId();
    }

    protected User() {
    }

    public User(Long id, String name, String surname, String email, String passwordHash,
                Instant lastLoginAt, Instant createdAt, UserRole role) {
        this(id, name, surname, email, passwordHash, lastLoginAt, createdAt, role, null);
    }

    public User(Long id, String name, String surname, String email, String passwordHash,
                Instant lastLoginAt, Instant createdAt, UserRole role, Organization organization) {
        this.organization = organization;
        this.id = id;
        this.name = name;
        this.surname = surname;
        this.email = email;
        this.passwordHash = passwordHash;
        this.lastLoginAt = lastLoginAt;
        this.createdAt = createdAt;
        this.role = role;
    }
}
