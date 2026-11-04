package phishing_simulation.com.phishing_simulation_system.domain.training;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignResult;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;

// Hibernate creates these columns; the runtime database is selected through environment settings.
@SuppressWarnings("JpaDataSourceORMInspection")
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TrainingAssignment {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Version
    // Hibernate reads and updates the optimistic-lock version through field access.
    @SuppressWarnings("unused")
    private long version;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "training_id", nullable = false)
    private Training training;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private User employee;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "assigned_by_id", nullable = false)
    private User assignedBy;
    @Column(nullable = false, updatable = false)
    private Instant assignedAt;
    private Instant materialAcknowledgedAt;
    private Instant completedAt;

    public TrainingAssignment(Training training, User employee, User assignedBy, Instant assignedAt) {
        this.training = Objects.requireNonNull(training, "Training is required");
        this.employee = Objects.requireNonNull(employee, "Employee is required");
        this.assignedBy = Objects.requireNonNull(assignedBy, "Assigning analyst is required");
        this.assignedAt = Objects.requireNonNull(assignedAt, "Assignment time is required");
        if (!training.isActive() || assignedAt.isBefore(training.getCreatedAt())) {
            throw new IllegalArgumentException("Assign an active training after its creation");
        }
    }

    public void acknowledgeMaterial(Instant time) {
        Objects.requireNonNull(time);
        if (time.isBefore(assignedAt)) {
            throw new IllegalArgumentException("Acknowledgement precedes assignment");
        }
        if (materialAcknowledgedAt == null) {
            materialAcknowledgedAt = time;
        }
    }

    public void requireReadyForAssessment(Instant time) {
        if (materialAcknowledgedAt == null || time.isBefore(materialAcknowledgedAt) || isCompleted()) {
            throw new IllegalStateException("Assessment requires acknowledged, unfinished training");
        }
    }

    /** The service saves assignment completion and the assessment result in one transaction. */
    public void completeFromAssessment(CampaignResult result) {
        Objects.requireNonNull(result, "Assessment is required");
        if (!sameIdentityAs(result.getTrainingAssignment())
                || !employee.sameIdentityAs(result.getTargetEmployee())
                || !result.isSuccessfulDetection()) {
            throw new IllegalArgumentException("A successful assessment for this assignment is required");
        }
        if (materialAcknowledgedAt == null || result.getSentAt().isBefore(materialAcknowledgedAt)) {
            throw new IllegalStateException("Material must be acknowledged before the assessment");
        }
        if (completedAt == null) {
            completedAt = result.getCompletedAt();
        }
    }

    public boolean isCompleted() { return completedAt != null; }

    public boolean sameIdentityAs(TrainingAssignment other) {
        return other != null && (this == other || id != null && id.equals(other.getId()));
    }
}
