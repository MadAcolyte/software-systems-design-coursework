package com.dev.backend.user;

import java.time.Instant;

/** A user's own profile or an engineer's view of a colleague; never includes the password hash. */
public record UserResponse(Long id, String name, String surname, String email, UserRole role,
                           Instant createdAt, Instant lastLoginAt, OrganizationRef organization) {
    public record OrganizationRef(Long id) {}

    public static UserResponse from(User user) {
        OrganizationRef organization = user.getOrganization() == null
                ? null : new OrganizationRef(user.getOrganization().getId());
        return new UserResponse(user.getId(), user.getName(), user.getSurname(), user.getEmail(), user.getRole(),
                user.getCreatedAt(), user.getLastLoginAt(), organization);
    }
}
