package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityTransaction;

import java.util.Objects;
import java.util.function.Function;

/** Shares one EntityManager across repository calls within a service transaction. */
public final class JpaUnitOfWork {
    private final EntityManagerFactory factory;
    private final ThreadLocal<EntityManager> current = new ThreadLocal<>();

    public JpaUnitOfWork(EntityManagerFactory factory) {
        this.factory = Objects.requireNonNull(factory);
    }

    public <T> T read(Function<EntityManager, T> action) {
        EntityManager active = current.get();
        if (active != null) {
            return action.apply(active);
        }
        try (EntityManager manager = factory.createEntityManager()) {
            return action.apply(manager);
        }
    }

    public void requireOutsideTransaction() {
        if (current.get() != null) throw new IllegalStateException("Provider calls require a committed transaction");
    }

    public <T> T inTransaction(Function<EntityManager, T> action) {
        EntityManager active = current.get();
        if (active != null) {
            return action.apply(active);
        }
        try (EntityManager manager = factory.createEntityManager()) {
            EntityTransaction transaction = manager.getTransaction();
            try {
                transaction.begin();
                current.set(manager);
                T result = action.apply(manager);
                transaction.commit();
                return result;
            } catch (RuntimeException | Error failure) {
                if (transaction.isActive()) {
                    transaction.rollback();
                }
                throw failure;
            } finally {
                current.remove();
            }
        }
    }
}
