package com.dev.backend.user;

/**
 * A user to create. The desktop sends a plain password; the server hashes it so the created user
 * can sign in. The ID and organization are assigned by the server, not supplied by the client.
 */
public record NewUser(String name, String surname, String email, String password, UserRole role) {
    @Override
    public String toString() {
        // Never print the plain password.
        return "NewUser[email=" + email + "]";
    }
}
