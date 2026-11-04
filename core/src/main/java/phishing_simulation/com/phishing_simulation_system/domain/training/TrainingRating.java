package phishing_simulation.com.phishing_simulation_system.domain.training;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;

// Hibernate creates these columns; the runtime database is selected through environment settings.
@SuppressWarnings("JpaDataSourceORMInspection")
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"reviewer_id", "training_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TrainingRating {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Version
    // Hibernate reads and updates the optimistic-lock version through field access.
    @SuppressWarnings("unused")
    private long version;
    @Column(nullable = false)
    private int score;
    @Lob
    private String commentText;
    @Column(nullable = false, updatable = false)
    private Instant createdAt;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "reviewer_id", nullable = false)
    private User reviewer;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "training_id", nullable = false)
    private Training training;
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "assignment_id", nullable = false, unique = true)
    private TrainingAssignment assignment;

    public TrainingRating(User reviewer, TrainingAssignment assignment, int score,
                          String commentText, Instant createdAt) {
        this.reviewer = Objects.requireNonNull(reviewer);
        this.assignment = Objects.requireNonNull(assignment);
        this.createdAt = Objects.requireNonNull(createdAt);
        if (!assignment.isCompleted() || !reviewer.sameIdentityAs(assignment.getEmployee())) {
            throw new IllegalArgumentException("Only the employee who completed this training may rate it");
        }
        if (createdAt.isBefore(assignment.getCompletedAt())) {
            throw new IllegalArgumentException("Rating precedes training completion");
        }
        this.training = assignment.getTraining();
        updateReview(score, commentText);
    }

    public void updateReview(int score, String commentText) {
        if (score < 1 || score > 5) {
            throw new IllegalArgumentException("Score must be between 1 and 5");
        }
        this.score = score;
        this.commentText = commentText;
    }
}
