package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.domain.training.Training;
import phishing_simulation.com.phishing_simulation_system.domain.repository.TrainingRepository;

import java.util.List;

public final class JpaTrainingRepository extends JpaEntityStore<Training> implements TrainingRepository {
    public JpaTrainingRepository(JpaUnitOfWork work) {
        super(work, Training.class);
    }

    @Override
    public List<Training> findAll() {
        return work.read(manager -> manager.createQuery(
                "select t from Training t join fetch t.creator order by t.createdAt desc", Training.class)
                .getResultList());
    }
}
