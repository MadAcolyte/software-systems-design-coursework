package phishing_simulation.com.phishing_simulation_system.service.auth;

import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.identity.UserRole;

import java.util.Objects;

/**
 * Created only from a verified session or trusted persisted job, never a request organization header.
 */
public record ActorContext(long organizationId, long userId, UserRole role) {
    public ActorContext {
        if (organizationId <= 0 || userId <= 0) throw new IllegalArgumentException("Persisted actor IDs are required");
        Objects.requireNonNull(role, "Role is required");
    }

    /**
     * Compatibility entry point for the retained desktop composition. Backend sessions supply IDs.
     */
    public static ActorContext from(User user) {
        Objects.requireNonNull(user, "Actor is required");
        if (user.getId() == null || user.getOrganization() == null || user.getOrganization().getId() == null)
            throw new IllegalArgumentException("Persisted actor is required");
        return new ActorContext(user.getOrganization().getId(), user.getId(), user.getUserRole());
    }
}
