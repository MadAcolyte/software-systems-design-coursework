package phishing_simulation.com.phishing_simulation_system.domain.repository;

import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import java.util.Optional;

public interface UserRepository extends CrudRepository<User> {

    void update(String previousEmail, User user);

    Optional<User> findByEmail(String email);
}
