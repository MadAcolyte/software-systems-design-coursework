package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.domain.repository.CrudRepository;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Deferred legacy entity store. Never expose this global CRUD capability through MVP tenant repositories. */
public class JpaEntityStore<T> implements CrudRepository<T> {
    protected final JpaUnitOfWork work;
    private final Class<T> entityType;

    public JpaEntityStore(JpaUnitOfWork work, Class<T> entityType) {
        this.work = Objects.requireNonNull(work);
        this.entityType = Objects.requireNonNull(entityType);
    }

    public void save(T entity) {
        Objects.requireNonNull(entity);
        work.inTransaction(manager -> {
            Object id = manager.getEntityManagerFactory().getPersistenceUnitUtil().getIdentifier(entity);
            if (id == null) {
                manager.persist(entity);
            } else {
                manager.merge(entity);
            }
            return null;
        });
    }

    public Optional<T> findById(long id) {
        return work.read(manager -> Optional.ofNullable(manager.find(entityType, id)));
    }

    public List<T> findAll() {
        return work.read(manager -> manager.createQuery(
                "select entity from " + entityType.getSimpleName() + " entity", entityType).getResultList());
    }

    public boolean delete(T entity) {
        Objects.requireNonNull(entity);
        return work.inTransaction(manager -> {
            Object id = manager.getEntityManagerFactory().getPersistenceUnitUtil().getIdentifier(entity);
            if (id == null) {
                return false;
            }
            T managed = manager.find(entityType, id);
            if (managed == null) {
                return false;
            }
            manager.remove(managed);
            return true;
        });
    }
}
