package com.dev.backend.training;

import com.dev.backend.error.ConflictException;
import com.dev.backend.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;

import java.time.Instant;
import java.util.Objects;

/** One employee's assignment of a training; acknowledging the material completes it. */
@Entity
@Table(name = "training_assignments")
@Getter
public class TrainingAssignment {
    @Id
    @GeneratedValue
    private Long id;
    @Version
    private long version;
    @ManyToOne(optional = false)
    @JoinColumn(name = "training_id", nullable = false)
    private Training training;
    @ManyToOne(optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private User employee;
    @ManyToOne(optional = false)
    @JoinColumn(name = "assigned_by_id", nullable = false)
    private User assignedBy;
    @Column(nullable = false, updatable = false)
    private Instant assignedAt;
    private Instant materialAcknowledgedAt;
    private Instant completedAt;

    protected TrainingAssignment() {
    }

    public TrainingAssignment(Training training, User employee, User assignedBy, Instant assignedAt) {
        this.training = Objects.requireNonNull(training, "Training is required");
        this.employee = Objects.requireNonNull(employee, "Employee is required");
        this.assignedBy = Objects.requireNonNull(assignedBy, "Assigning analyst is required");
        this.assignedAt = Objects.requireNonNull(assignedAt, "Assignment time is required");
    }

    public void acknowledgeMaterial(Instant time) {
        Objects.requireNonNull(time);
        if (time.isBefore(assignedAt)) {
            throw new ConflictException("Acknowledgement precedes assignment");
        }
        if (materialAcknowledgedAt == null) {
            materialAcknowledgedAt = time;
        }
        if (completedAt == null) {
            completedAt = time;
        }
    }

    public boolean isCompleted() {
        return completedAt != null;
    }
}
