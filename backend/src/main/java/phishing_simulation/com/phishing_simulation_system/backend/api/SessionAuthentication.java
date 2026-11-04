package phishing_simulation.com.phishing_simulation_system.backend.api;

import jakarta.persistence.EntityManagerFactory;
import org.springframework.stereotype.Service;
import phishing_simulation.com.phishing_simulation_system.domain.identity.LoginAttempt;
import phishing_simulation.com.phishing_simulation_system.domain.identity.LoginResult;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork;
import phishing_simulation.com.phishing_simulation_system.service.auth.CredentialVerifier;
import phishing_simulation.com.phishing_simulation_system.service.auth.PasswordHasher;
import phishing_simulation.com.phishing_simulation_system.service.auth.SessionIdentity;

import java.time.Clock;
import java.util.Arrays;

/**
 * Restricted authentication bootstrap: the only lookup by organization code and credentials.
 * Queries remain explicitly scoped; no unscoped repository is exposed to controllers.
 */
@Service
public final class SessionAuthentication {
    private final JpaUnitOfWork work;
    private final CredentialVerifier verifier = new CredentialVerifier(new PasswordHasher());
    private final Clock clock;

    public SessionAuthentication(EntityManagerFactory factory, Clock clock) {
        work = new JpaUnitOfWork(factory);
        this.clock = clock;
    }

    public SessionIdentity login(String code, String email, char[] password) {
        try {
            Attempt attempt = work.inTransaction(em -> {
                User user = em.createQuery("select u from User u join fetch u.organization o where o.code = :code and u.email = :email", User.class)
                        .setParameter("code", code).setParameter("email", email)
                        .getResultStream().findFirst().orElse(null);
                LoginResult result = verifier.verify(user, password);
                if (result == LoginResult.SUCCESS) user.recordLogin(clock.instant());
                em.persist(new LoginAttempt(user, clock.instant(), result, null, null));
                return new Attempt(result, result == LoginResult.SUCCESS ? SessionIdentity.from(user) : null);
            });
            if (attempt.result != LoginResult.SUCCESS)
                throw new ApiFailure(401, attempt.result.name(), switch (attempt.result) {
                    case ACCOUNT_BLOCKED -> "Account is disabled or blocked";
                    case EMAIL_NOT_VERIFIED -> "Email is not verified";
                    default -> "Invalid organization, email or password";
                });
            return attempt.identity;
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    public SessionIdentity current(SessionIdentity stored) {
        return work.read(em -> em.createQuery(
                        "select u from User u join fetch u.organization o where o.id = :org and u.id = :id", User.class)
                .setParameter("org", stored.organizationId()).setParameter("id", stored.userId())
                .getResultStream().filter(u -> u.getDeletedAt() == null && u.canLogin()
                        && u.getUserRole() == stored.role())
                .map(SessionIdentity::from).findFirst()
                .orElseThrow(() -> new ApiFailure(401, "SESSION_EXPIRED", "Session expired; sign in again")));
    }

    private record Attempt(LoginResult result, SessionIdentity identity) {
    }
}
