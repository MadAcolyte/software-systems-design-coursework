package com.dev.backend.user;

/** Changes to a user. Role and password are optional: a null/blank value leaves the current one unchanged. */
public record ProfileEdit(String name, String surname, String email, UserRole role, String password) {
    @Override
    public String toString() {
        // Never print the plain password.
        return "ProfileEdit[email=" + email + ", role=" + role + "]";
    }
}
