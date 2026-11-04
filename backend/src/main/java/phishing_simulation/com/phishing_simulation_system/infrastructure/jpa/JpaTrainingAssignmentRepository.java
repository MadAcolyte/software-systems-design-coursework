package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.domain.training.TrainingAssignment;
import phishing_simulation.com.phishing_simulation_system.domain.repository.TrainingAssignmentRepository;

import java.util.List;

public final class JpaTrainingAssignmentRepository extends JpaEntityStore<TrainingAssignment>
        implements TrainingAssignmentRepository {
    public JpaTrainingAssignmentRepository(JpaUnitOfWork work) {
        super(work, TrainingAssignment.class);
    }

    @Override
    public List<TrainingAssignment> findAll() {
        return work.read(manager -> manager.createQuery(
                "select a from TrainingAssignment a join fetch a.training join fetch a.employee " +
                        "join fetch a.assignedBy order by a.assignedAt desc", TrainingAssignment.class)
                .getResultList());
    }
}
