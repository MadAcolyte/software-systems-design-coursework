package phishing_simulation.com.phishing_simulation_system.domain.repository;

import phishing_simulation.com.phishing_simulation_system.domain.training.Training;
import phishing_simulation.com.phishing_simulation_system.domain.training.TrainingAssignment;
import phishing_simulation.com.phishing_simulation_system.domain.training.TrainingRating;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;

import java.util.List;
import java.util.Optional;

public interface TrainingRatingRepository extends CrudRepository<TrainingRating> {
    Optional<TrainingRating> findByAssignment(TrainingAssignment assignment);

    Optional<TrainingRating> findByReviewerAndTraining(User reviewer, Training training);

    List<TrainingRating> findByTraining(Training training);

}
