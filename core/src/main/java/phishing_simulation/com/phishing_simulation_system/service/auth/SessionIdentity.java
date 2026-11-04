package phishing_simulation.com.phishing_simulation_system.service.auth;

import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.identity.UserRole;

/**
 * Explicit allowlist of session fields; no entity or credential escapes persistence.
 */
public record SessionIdentity(long userId, long organizationId, String organizationCode,
                              String fullName, UserRole role) {
    public static SessionIdentity from(User user) {
        return new SessionIdentity(user.getId(), user.getOrganization().getId(),
                user.getOrganization().getCode(), user.getFullName(), user.getUserRole());
    }

    public ActorContext actor() {
        return new ActorContext(organizationId, userId, role);
    }
}
