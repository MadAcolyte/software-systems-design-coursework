package com.dev.backend.organization;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.Getter;

import java.util.Objects;

@Entity
@Table(name = "organizations")
@Getter
public class Organization {
    @Id
    private Long id;

    protected Organization() {
    }

    public Organization(Long id) {
        this.id = Objects.requireNonNull(id, "Organization ID is required");
    }

    @Override
    public boolean equals(Object other) {
        return this == other || other instanceof Organization organization
                && getId() != null && getId().equals(organization.getId());
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(getId());
    }
}
