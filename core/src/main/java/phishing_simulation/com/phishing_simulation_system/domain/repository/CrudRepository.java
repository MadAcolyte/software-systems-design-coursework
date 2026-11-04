package phishing_simulation.com.phishing_simulation_system.domain.repository;

import java.util.List;
import java.util.Optional;

/** Deferred legacy CRUD. MVP tenant services must use OrganizationRepository, which exposes no global lookup. */
public interface CrudRepository<T> {
    void save(T entity);

    Optional<T> findById(long id);

    List<T> findAll();

    boolean delete(T entity);
}
