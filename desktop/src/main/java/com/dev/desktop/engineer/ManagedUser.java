package com.dev.desktop.engineer;

import com.dev.desktop.user.UserRole;

/** A user account as shown on the engineer's User Management screen. */
public record ManagedUser(long id, String name, String surname, String email, UserRole role) {
    public String fullName() {
        return (name == null ? "" : name).concat(surname == null ? "" : " " + surname).trim();
    }
}
