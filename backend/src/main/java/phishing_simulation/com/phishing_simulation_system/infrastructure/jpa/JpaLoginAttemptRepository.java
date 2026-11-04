package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.domain.identity.LoginAttempt;
import phishing_simulation.com.phishing_simulation_system.domain.repository.LoginAttemptRepository;

import java.util.List;

public final class JpaLoginAttemptRepository extends JpaEntityStore<LoginAttempt>
        implements LoginAttemptRepository {
    public JpaLoginAttemptRepository(JpaUnitOfWork work) {
        super(work, LoginAttempt.class);
    }

    @Override
    public List<LoginAttempt> findAll() {
        return work.read(manager -> manager.createQuery(
                "select a from LoginAttempt a left join fetch a.user order by a.attemptedAt desc",
                LoginAttempt.class).getResultList());
    }
}
