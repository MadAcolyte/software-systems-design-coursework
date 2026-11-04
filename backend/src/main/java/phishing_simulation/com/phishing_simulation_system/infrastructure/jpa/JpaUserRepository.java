package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import jakarta.persistence.PersistenceException;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.repository.UserRepository;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

public final class JpaUserRepository extends JpaEntityStore<User> implements UserRepository {
    public JpaUserRepository(JpaUnitOfWork work) {
        super(work, User.class);
    }

    @Override
    public void update(String previousEmail, User user) {
        Objects.requireNonNull(previousEmail);
        Objects.requireNonNull(user);
        work.inTransaction(manager -> {
            User stored = user.getId() == null ? null : manager.find(User.class, user.getId());
            if (stored == null || !stored.getEmail().equals(previousEmail.strip().toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException("User no longer exists");
            }
            stored.getOrganization().requireSame(user.getOrganization());
            manager.merge(user);
            return null;
        });
    }

    @Override
    public Optional<User> findByEmail(String email) {
        if (email == null) {
            return Optional.empty();
        }
        return work.read(manager -> manager.createQuery(
                        "select u from User u where u.email = :email", User.class)
                .setParameter("email", email.strip().toLowerCase(Locale.ROOT))
                .getResultStream().findFirst());
    }

    @Override
    public List<User> findAll() {
        return super.findAll();
    }

    @Override
    public boolean delete(User user) {
        try {
            return super.delete(user);
        } catch (PersistenceException failure) {
            throw new IllegalArgumentException(
                    "The database rejected permanent deletion. Related records may still reference this account. "
                            + "Disabling an account does not remove those records.", failure);
        }
    }
}
