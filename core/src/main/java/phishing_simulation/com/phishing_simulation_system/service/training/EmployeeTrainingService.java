package phishing_simulation.com.phishing_simulation_system.service.training;

import phishing_simulation.com.phishing_simulation_system.service.persistence.ApplicationPersistence;

import phishing_simulation.com.phishing_simulation_system.domain.communication.ChatMessage;
import phishing_simulation.com.phishing_simulation_system.domain.communication.Conversation;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.identity.UserRole;
import phishing_simulation.com.phishing_simulation_system.domain.repository.TrainingAssignmentRepository;
import phishing_simulation.com.phishing_simulation_system.domain.repository.TrainingRatingRepository;
import phishing_simulation.com.phishing_simulation_system.domain.training.TrainingAssignment;
import phishing_simulation.com.phishing_simulation_system.domain.training.TrainingRating;

import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Employee-facing training progress and support conversations.
 */
public final class EmployeeTrainingService {
    private final ApplicationPersistence work;
    private final TrainingAssignmentRepository assignments;
    private final TrainingRatingRepository ratings;
    private final User employee;
    private final Clock clock;

    public EmployeeTrainingService(ApplicationPersistence work, User employee, Clock clock) {
        this.work = Objects.requireNonNull(work);
        this.assignments = work.assignments();
        this.ratings = work.ratings();
        this.employee = Objects.requireNonNull(employee);
        if (employee.getUserRole() != UserRole.EMPLOYEE) {
            throw new IllegalArgumentException("An employee account is required.");
        }
        this.clock = Objects.requireNonNull(clock);
    }

    public List<TrainingAssignment> assignments() {
        return assignments.findAll().stream()
                .filter(assignment -> assignment.getEmployee().sameIdentityAs(employee)).toList();
    }

    public List<TrainingAssignment> completed() {
        return assignments().stream().filter(TrainingAssignment::isCompleted).toList();
    }

    public void acknowledge(TrainingAssignment assignment) {
        requireOwned(assignment);
        work.inTransaction(manager -> {
            TrainingAssignment managed = manager.find(TrainingAssignment.class, assignment.getId());
            if (managed == null || !managed.getEmployee().sameIdentityAs(employee)) {
                throw new IllegalArgumentException("Training assignment is unavailable.");
            }
            managed.acknowledgeMaterial(clock.instant());
            return null;
        });
    }

    public Optional<TrainingRating> rating(TrainingAssignment assignment) {
        requireCompleted(assignment);
        return ratings.findByReviewerAndTraining(employee, assignment.getTraining());
    }

    public void saveRating(TrainingAssignment assignment, int score, String comment) {
        requireCompleted(assignment);
        TrainingRating existing = rating(assignment).orElse(null);
        if (existing == null) {
            ratings.save(new TrainingRating(employee, assignment, score, comment, clock.instant()));
        } else {
            existing.updateReview(score, comment);
            ratings.save(existing);
        }
    }

    public void deleteRating(TrainingAssignment assignment) {
        requireCompleted(assignment);
        rating(assignment).ifPresent(ratings::delete);
    }

    public List<ChatMessage> messages(TrainingAssignment assignment) {
        requireCompleted(assignment);
        return work.read(manager -> manager.conversationForTraining(assignment.getId())
                .map(Conversation::getMessages).orElseGet(List::of));
    }

    public void sendMessage(TrainingAssignment assignment, String content) {
        requireCompleted(assignment);
        work.inTransaction(manager -> {
            TrainingAssignment managed = manager.find(TrainingAssignment.class, assignment.getId());
            if (managed == null || !managed.isCompleted() || !managed.getEmployee().sameIdentityAs(employee)) {
                throw new IllegalArgumentException("Complete the training before joining its discussion.");
            }
            Conversation conversation = manager.conversationForTraining(assignment.getId()).orElse(null);
            if (conversation == null) {
                conversation = new Conversation(managed, clock.instant());
                manager.persist(conversation);
            }
            manager.persist(conversation.addHumanMessage(manager.getReference(User.class, employee.getId()),
                    content, clock.instant()));
            return null;
        });
    }

    private void requireCompleted(TrainingAssignment assignment) {
        requireOwned(assignment);
        if (!assignment.isCompleted()) {
            throw new IllegalArgumentException("Complete the training before joining its discussion.");
        }
    }

    private void requireOwned(TrainingAssignment assignment) {
        if (assignment == null || assignment.getId() == null || !assignment.getEmployee().sameIdentityAs(employee)) {
            throw new IllegalArgumentException("Select one of your training assignments.");
        }
    }
}
