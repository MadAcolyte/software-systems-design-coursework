package phishing_simulation.com.phishing_simulation_system.domain.campaign;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.training.TrainingAssignment;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

// The backend migration owns the schema; shared annotations describe its mapping.
@SuppressWarnings("JpaDataSourceORMInspection")
@Entity
@Table(uniqueConstraints = @UniqueConstraint(name = "uq_campaign_employee", columnNames = {"campaign_id", "employee_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CampaignResult {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Version
    // Hibernate reads and updates the optimistic-lock version through field access.
    @SuppressWarnings("unused")
    private long version;
    @Column(nullable = false, unique = true, updatable = false)
    // JPA must restore the persisted token when hydrating an existing result.
    @SuppressWarnings("FieldMayBeFinal")
    private String trackingToken = UUID.randomUUID().toString();
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SimulationState state = SimulationState.PENDING;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SimulationOutcome outcome = SimulationOutcome.UNDETERMINED;
    private Instant scheduledFor;
    private Instant sentAt;
    private Instant openedAt;
    private Instant clickedAt;
    private Instant dataSubmittedAt;
    private Instant aiEngagedAt;
    private Instant reportedAt;
    private Instant completedAt;
    private Instant lastObservedAt;
    private boolean analystReviewRequired;
    @Column(nullable = false)
    private long eventSequence;
    private String closureReason;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "campaign_id", nullable = false)
    private Campaign campaign;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private User targetEmployee;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false, updatable = false)
    private phishing_simulation.com.phishing_simulation_system.domain.identity.Organization organization;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "training_assignment_id")
    private TrainingAssignment trainingAssignment;

    // Use Campaign.addTarget so both sides of the association stay consistent.
    CampaignResult(Campaign campaign, User employee, Instant scheduledFor, TrainingAssignment assignment) {
        this.campaign = Objects.requireNonNull(campaign);
        this.targetEmployee = Objects.requireNonNull(employee);
        this.organization = campaign.getOrganization();
        validateOwnership();
        CampaignResultValidator.validateTrainingAssignment(employee, assignment);
        this.scheduledFor = scheduledFor;
        this.trainingAssignment = assignment;
    }

    @PrePersist @PreUpdate
    private void validateOwnership() {
        CampaignResultValidator.validateOwnership(this);
    }

    /** Called by Campaign.updateDraft after validating the complete replacement draft. */
    void rescheduleDraft(Instant scheduledFor) {
        this.scheduledFor = Objects.requireNonNull(scheduledFor);
    }

    public void markSent(Instant time) {
        Objects.requireNonNull(time, "Send time is required");
        if (sentAt != null) {
            return;
        }
        requireReadyToSend(time);
        sentAt = time;
        lastObservedAt = time;
        state = SimulationState.SENT;
    }

    /** Provider evidence can arrive after closure. Preserve the outcome and flag that race. */
    public void recordProviderAcceptance(Instant time) {
        Objects.requireNonNull(time);
        boolean race = campaign.getStatus() != CampaignStatus.ACTIVE
                || !campaign.getSchedule().contains(time) || isCompleted();
        if (sentAt == null) {
            sentAt = time;
            if (!isCompleted()) state = SimulationState.SENT;
        }
        if (lastObservedAt == null || time.isAfter(lastObservedAt)) lastObservedAt = time;
        if (race) analystReviewRequired = true;
    }

    /** Validates delivery before the external email sender is called. */
    public void requireReadyToSend(Instant time) {
        CampaignResultValidator.requireReadyToSend(this, time);
    }

    public void recordOpened(Instant time) { observe(SimulationEventType.OPENED, time); }
    public void recordClicked(Instant time) { observe(SimulationEventType.CLICKED, time); }
    public void recordDataSubmitted(Instant time) { observe(SimulationEventType.DATA_SUBMITTED, time); }
    /** Employee reply, never outgoing AI text or support input. */
    public void recordAiEngaged(Instant time) { observe(SimulationEventType.REPLIED, time); }
    public void recordReported(Instant time) { observe(SimulationEventType.REPORTED, time); }

    public record Decision(EventDisposition disposition, EventReason reason) {}

    /** Domain reducer; persistence callers must hold campaign then simulation locks. */
    public Decision observe(SimulationEventType type, Instant time) {
        Objects.requireNonNull(type);
        Objects.requireNonNull(time);
        expire(time);
        var rejection = CampaignResultValidator.checkObservation(this, time);
        if (rejection.isPresent()) return rejection.get();
        switch (type) {
            case OPENED -> { if (openedAt == null) openedAt = time; }
            case REPLIED -> { if (aiEngagedAt == null) aiEngagedAt = time; }
            case CLICKED -> { if (clickedAt == null) clickedAt = time; }
            case REPORTED -> { if (reportedAt == null) reportedAt = time; }
            case DATA_SUBMITTED -> { if (dataSubmittedAt == null) dataSubmittedAt = time; }
        }
        lastObservedAt = time;
        if (outcome != SimulationOutcome.UNDETERMINED)
            return new Decision(EventDisposition.IGNORED, EventReason.TERMINAL_OUTCOME);
        if (type == SimulationEventType.CLICKED || type == SimulationEventType.REPORTED) {
            outcome = type == SimulationEventType.REPORTED ? SimulationOutcome.SUCCESSFUL_DETECTION : SimulationOutcome.FAILED;
            state = SimulationState.COMPLETED;
            completedAt = time;
            return new Decision(EventDisposition.ACCEPTED, EventReason.FIRST_ACTION);
        }
        return new Decision(EventDisposition.ACCEPTED, EventReason.OBSERVATION);
    }

    /** Called under lock, including for duplicate and late attempts. Rolled back with the event. */
    public long nextEventSequence() { return ++eventSequence; }

    /** Enforce the end-exclusive boundary even when no expiry worker has run. */
    public void expire(Instant time) {
        Objects.requireNonNull(time);
        if (!isCompleted() && !time.isBefore(campaign.getSchedule().getEndsAt())) close(time);
    }

    /** Unknown initial delivery is a technical closure, never employee nonresponse. */
    public void expireUncertainDelivery(Instant time) {
        if (time.isBefore(campaign.getSchedule().getEndsAt())) return;
        if (isCompleted() && !"UNSENT_AT_EXPIRY".equals(closureReason)) return;
        if (sentAt != null) { expire(time); return; }
        state = SimulationState.CANCELLED;
        completedAt = campaign.getSchedule().getEndsAt();
        lastObservedAt = time;
        closureReason = "DELIVERY_UNRESOLVED_AT_EXPIRY";
        analystReviewRequired = true;
    }

    /** Early completion cancels unresolved participants; only scheduled expiry awards NO_RESPONSE. */
    public void close(Instant time) {
        Objects.requireNonNull(time);
        if (isCompleted()) return;
        CampaignResultValidator.validateClosureTime(this, time);
        boolean expired = !time.isBefore(campaign.getSchedule().getEndsAt());
        if (sentAt != null && expired) {
            outcome = SimulationOutcome.NO_RESPONSE;
            state = SimulationState.COMPLETED;
            completedAt = campaign.getSchedule().getEndsAt();
            closureReason = "SCHEDULED_EXPIRY";
        } else {
            state = SimulationState.CANCELLED;
            completedAt = time;
            closureReason = expired ? "UNSENT_AT_EXPIRY" : "ADMINISTRATIVE_COMPLETION";
        }
        lastObservedAt = time;
    }

    public boolean isCompleted() {
        return state == SimulationState.COMPLETED || state == SimulationState.CANCELLED;
    }

    // Keep the positive domain predicate for callers.
    @SuppressWarnings("BooleanMethodIsAlwaysInverted")
    public boolean isSuccessfulDetection() { return outcome == SimulationOutcome.SUCCESSFUL_DETECTION; }

    public boolean sameIdentityAs(CampaignResult other) {
        return other != null && (this == other || id != null && id.equals(other.getId()));
    }
}
