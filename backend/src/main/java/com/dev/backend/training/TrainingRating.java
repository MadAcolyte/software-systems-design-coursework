package com.dev.backend.training;

import com.dev.backend.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import lombok.Getter;

import java.time.Instant;
import java.util.Objects;

/** The employee's own review of a training they completed; one rating per employee and training. */
@Entity
@Table(name = "training_ratings",
        uniqueConstraints = @UniqueConstraint(columnNames = {"reviewer_id", "training_id"}))
@Getter
public class TrainingRating {
    @Id
    @GeneratedValue
    private Long id;
    @Version
    private long version;
    @Column(nullable = false)
    private int score;
    @Lob
    private String commentText;
    @Column(nullable = false, updatable = false)
    private Instant createdAt;
    @ManyToOne(optional = false)
    @JoinColumn(name = "reviewer_id", nullable = false)
    private User reviewer;
    @ManyToOne(optional = false)
    @JoinColumn(name = "training_id", nullable = false)
    private Training training;
    @OneToOne(optional = false)
    @JoinColumn(name = "assignment_id", nullable = false, unique = true)
    private TrainingAssignment assignment;

    protected TrainingRating() {
    }

    public TrainingRating(User reviewer, TrainingAssignment assignment, int score,
                          String commentText, Instant createdAt) {
        this.reviewer = Objects.requireNonNull(reviewer);
        this.assignment = Objects.requireNonNull(assignment);
        this.createdAt = Objects.requireNonNull(createdAt);
        if (!assignment.isCompleted() || !reviewer.getId().equals(assignment.getEmployee().getId())) {
            throw new IllegalArgumentException("Only the employee who completed this training may rate it");
        }
        if (createdAt.isBefore(assignment.getCompletedAt())) {
            throw new IllegalArgumentException("Rating precedes training completion");
        }
        this.training = assignment.getTraining();
        updateReview(score, commentText);
    }

    public void updateReview(int score, String commentText) {
        this.score = TrainingValidation.requireRatingScore(score);
        this.commentText = commentText;
    }
}
