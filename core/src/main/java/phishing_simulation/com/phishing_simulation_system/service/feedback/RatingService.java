package phishing_simulation.com.phishing_simulation_system.service.feedback;

import phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignResult;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.PhishingTemplate;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.Rating;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.repository.RatingRepository;
import phishing_simulation.com.phishing_simulation_system.domain.repository.TrainingRatingRepository;
import phishing_simulation.com.phishing_simulation_system.domain.training.Training;
import phishing_simulation.com.phishing_simulation_system.domain.training.TrainingAssignment;
import phishing_simulation.com.phishing_simulation_system.domain.training.TrainingRating;

import java.time.Clock;
import java.util.List;
import java.util.Objects;

// Integration entry points retained until the corresponding UI or provider is connected.
@SuppressWarnings("unused")
public class RatingService {
    private final RatingRepository ratingRepository;
    private final TrainingRatingRepository trainingRatingRepository;
    private final Clock clock;

    public RatingService(RatingRepository ratingRepository,
                         TrainingRatingRepository trainingRatingRepository, Clock clock) {
        this.ratingRepository = Objects.requireNonNull(ratingRepository, "Rating repository is required");
        this.trainingRatingRepository = Objects.requireNonNull(trainingRatingRepository,
                "Training rating repository is required");
        this.clock = Objects.requireNonNull(clock, "Clock is required");
    }

    private static void requireAuthor(User editor, User author) {
        if (!author.sameIdentityAs(editor)) {
            throw new IllegalArgumentException("Only the reviewer can edit a rating");
        }
    }

    public Rating rateTemplate(User reviewer, CampaignResult simulation, int score, String commentText) {
        Objects.requireNonNull(simulation, "Simulation is required");
        if (ratingRepository.findByReviewerAndTemplate(reviewer, simulation.getCampaign().getTemplate()).isPresent()) {
            throw new IllegalStateException("This template has already been rated");
        }
        Rating rating = new Rating(reviewer, simulation, score, commentText, clock.instant());
        ratingRepository.save(rating);
        return rating;
    }

    public TrainingRating rateTraining(User reviewer, TrainingAssignment assignment,
                                       int score, String commentText) {
        Objects.requireNonNull(assignment, "Training assignment is required");
        if (trainingRatingRepository.findByReviewerAndTraining(reviewer, assignment.getTraining()).isPresent()) {
            throw new IllegalStateException("This training has already been rated");
        }
        TrainingRating rating = new TrainingRating(reviewer, assignment, score, commentText, clock.instant());
        trainingRatingRepository.save(rating);
        return rating;
    }

    public void updateTemplateRating(User editor, Rating rating, int score, String commentText) {
        Objects.requireNonNull(rating, "Rating is required");
        requireAuthor(editor, rating.getReviewer());
        rating.updateReview(score, commentText);
        ratingRepository.save(rating);
    }

    public void updateTrainingRating(User editor, TrainingRating rating, int score, String commentText) {
        Objects.requireNonNull(rating, "Training rating is required");
        requireAuthor(editor, rating.getReviewer());
        rating.updateReview(score, commentText);
        trainingRatingRepository.save(rating);
    }

    public List<Rating> findForTemplate(PhishingTemplate template) {
        return ratingRepository.findByTemplate(Objects.requireNonNull(template, "Template is required"));
    }

    public List<TrainingRating> findForTraining(Training training) {
        return trainingRatingRepository.findByTraining(Objects.requireNonNull(training, "Training is required"));
    }
}
