package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.domain.repository.TrainingRatingRepository;
import phishing_simulation.com.phishing_simulation_system.domain.training.Training;
import phishing_simulation.com.phishing_simulation_system.domain.training.TrainingAssignment;
import phishing_simulation.com.phishing_simulation_system.domain.training.TrainingRating;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;

import java.util.List;
import java.util.Optional;

public final class JpaTrainingRatingRepository extends JpaEntityStore<TrainingRating>
        implements TrainingRatingRepository {
    public JpaTrainingRatingRepository(JpaUnitOfWork work) {
        super(work, TrainingRating.class);
    }

    @Override
    public Optional<TrainingRating> findByAssignment(TrainingAssignment assignment) {
        return work.read(manager -> manager.createQuery(
                        "select r from TrainingRating r where r.assignment = :assignment", TrainingRating.class)
                .setParameter("assignment", assignment).getResultStream().findFirst());
    }

    @Override
    public Optional<TrainingRating> findByReviewerAndTraining(User reviewer, Training training) {
        return work.read(manager -> manager.createQuery(
                        "select r from TrainingRating r where r.reviewer = :reviewer and r.training = :training",
                        TrainingRating.class)
                .setParameter("reviewer", reviewer).setParameter("training", training)
                .getResultStream().findFirst());
    }

    @Override
    public List<TrainingRating> findByTraining(Training training) {
        return work.read(manager -> manager.createQuery(
                        "select r from TrainingRating r join fetch r.reviewer where r.training = :training",
                        TrainingRating.class)
                .setParameter("training", training).getResultList());
    }
}
