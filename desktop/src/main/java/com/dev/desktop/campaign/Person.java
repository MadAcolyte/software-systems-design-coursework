package com.dev.desktop.campaign;

import com.dev.desktop.auth.UserRole;

/** A user of the organization as campaigns show them: the assigned analyst or a targeted employee. */
public record Person(long id, String name, String surname, String email, UserRole role) {
    @Override
    public String toString() {
        return (name + " " + surname).trim() + " <" + email + ">";
    }
}
