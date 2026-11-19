package com.dev.desktop.auth;

import com.dev.desktop.user.UserRole;

/** Identity returned by the authenticated backend, without persistence or password data. */
public record AuthenticatedUser(long id, String name, String surname, String email,
                                UserRole role, Long organizationId) {
    public AuthenticatedUser(long id, String name, String surname, String email, UserRole role) {
        this(id, name, surname, email, role, null);
    }
}
