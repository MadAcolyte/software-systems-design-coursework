package phishing_simulation.com.phishing_simulation_system.domain.campaign;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import phishing_simulation.com.phishing_simulation_system.domain.identity.Organization;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.training.TrainingAssignment;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

// The backend migration owns the schema; shared annotations describe its mapping.
@SuppressWarnings("JpaDataSourceORMInspection")
@Entity
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Campaign {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private String name;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Organization organization;
    @Column(unique = true, updatable = false)
    private String seedKey;
    @Column(nullable = false, updatable = false)
    private Instant createdAt;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CampaignStatus status = CampaignStatus.DRAFT;
    @Setter(AccessLevel.NONE)
    private Instant completedAt;
    @Setter(AccessLevel.NONE)
    @Enumerated(EnumType.STRING)
    private CampaignCompletionReason completionReason;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "template_id", nullable = false)
    private PhishingTemplate template;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "manager_id", nullable = false)
    private User manager;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "analyst_id", nullable = false)
    private User analyst;
    @Embedded
    private CampaignSchedule schedule;
    @OneToMany(mappedBy = "campaign", cascade = CascadeType.ALL, orphanRemoval = true)
    @Setter(AccessLevel.NONE)
    private List<CampaignResult> targets = new ArrayList<>();
    public Campaign(String name, PhishingTemplate template, User manager, User analyst, CampaignSchedule schedule, Instant createdAt) {
        CampaignValidator.validateDetails(name, template, manager, analyst, schedule, createdAt);
        this.name = name;
        this.template = template;
        this.manager = manager;
        this.analyst = analyst;
        this.organization = manager.getOrganization();
        this.schedule = schedule;
        this.createdAt = createdAt;
    }

    @PrePersist
    @PreUpdate
    private void validateOwnership() {
        CampaignValidator.validateOwnership(organization, manager, analyst, template);
    }

    public void recordCompletion(Instant now) {
        complete();
        boolean expired = !now.isBefore(schedule.getEndsAt());
        completedAt = expired ? schedule.getEndsAt() : now;
        completionReason = expired ? CampaignCompletionReason.SCHEDULED_EXPIRY
                : CampaignCompletionReason.ADMINISTRATIVE_COMPLETION;
    }

    public List<CampaignResult> getTargets() {
        return Collections.unmodifiableList(targets);
    }

    // Callers may use the created entity when composing domain operations.
    @SuppressWarnings("UnusedReturnValue")
    public CampaignResult addTarget(User employee, Instant scheduledFor) {
        return addTarget(employee, scheduledFor, null);
    }

    public CampaignResult addTarget(User employee, Instant scheduledFor, TrainingAssignment assignment) {
        CampaignValidator.validateTarget(this, employee, scheduledFor);
        CampaignResult result = new CampaignResult(this, employee, scheduledFor, assignment);
        targets.add(result);
        return result;
    }

    /**
     * Validate the complete draft before replacing its details and targets.
     */
    public void updateDraft(String name, PhishingTemplate template, User analyst,
                            CampaignSchedule schedule, List<User> employees) {
        CampaignValidator.validateDraftUpdate(this, name, template, analyst, schedule, employees);
        List<CampaignResult> updatedTargets = new ArrayList<>();
        for (User employee : employees) {
            CampaignResult target = targets.stream()
                    .filter(existing -> existing.getTargetEmployee().sameIdentityAs(employee))
                    .findFirst().orElseGet(() -> new CampaignResult(this, employee, schedule.getStartsAt(), null));
            target.rescheduleDraft(schedule.getStartsAt());
            updatedTargets.add(target);
        }
        this.name = name;
        this.template = template;
        this.analyst = analyst;
        this.schedule = schedule;
        targets.clear();
        targets.addAll(updatedTargets);
    }

    public void start() {
        CampaignValidator.validateStart(this);
        status = CampaignStatus.ACTIVE;
    }

    public void pause() {
        CampaignValidator.validatePause(this);
        status = CampaignStatus.PAUSED;
    }

    public void complete() {
        CampaignValidator.validateCompletion(this);
        status = CampaignStatus.COMPLETED;
    }
}
