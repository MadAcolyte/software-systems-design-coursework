package phishing_simulation.com.phishing_simulation_system.service.auth;

import phishing_simulation.com.phishing_simulation_system.domain.identity.User;

import java.util.Objects;
import java.util.Optional;

/**
 * One local desktop session, not a server-side multi-user session manager.
 */
public class SessionContext {
    private AuthenticatedUser currentUser;

    public synchronized Optional<AuthenticatedUser> currentUser() {
        return Optional.ofNullable(currentUser);
    }

    public synchronized void authenticate(User user) {
        currentUser = AuthenticatedUser.from(Objects.requireNonNull(user, "User is required"));
    }

    public synchronized void clear() {
        currentUser = null;
    }
}
