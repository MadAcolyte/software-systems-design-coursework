package phishing_simulation.com.phishing_simulation_system.domain.campaign;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;

/** A phishing-template review, qualified by a report-first simulation result. */
// Hibernate creates these columns; the runtime database is selected through environment settings.
@SuppressWarnings("JpaDataSourceORMInspection")
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"reviewer_id", "template_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Rating {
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
    @JoinColumn(name = "template_id", nullable = false)
    private PhishingTemplate template;
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "simulation_id", nullable = false, unique = true)
    private CampaignResult simulation;

    public Rating(User reviewer, CampaignResult simulation, int score, String commentText, Instant createdAt) {
        this.reviewer = Objects.requireNonNull(reviewer);
        this.simulation = Objects.requireNonNull(simulation);
        this.createdAt = Objects.requireNonNull(createdAt);
        if (!simulation.isSuccessfulDetection() || !reviewer.sameIdentityAs(simulation.getTargetEmployee())) {
            throw new IllegalArgumentException("Only the employee who successfully detected this simulation may rate it");
        }
        if (createdAt.isBefore(simulation.getCompletedAt())) {
            throw new IllegalArgumentException("Rating precedes successful detection");
        }
        this.template = simulation.getCampaign().getTemplate();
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
