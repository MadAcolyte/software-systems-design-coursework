package phishing_simulation.com.phishing_simulation_system.service.auth;

import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.identity.UserRole;

import java.util.Objects;

/**
 * UI-safe session view; it never exposes the stored password hash.
 */
public record AuthenticatedUser(String email, String fullName, UserRole role) {
    public AuthenticatedUser {
        Objects.requireNonNull(email, "Email is required");
        Objects.requireNonNull(fullName, "Name is required");
        Objects.requireNonNull(role, "Role is required");
    }

    public static AuthenticatedUser from(User user) {
        Objects.requireNonNull(user, "User is required");
        return new AuthenticatedUser(user.getEmail(), user.getFullName(), user.getUserRole());
    }
}
