package com.dev.backend.campaign;

import com.dev.backend.error.ConflictException;
import com.dev.backend.error.InvalidInputException;
import com.dev.backend.organization.Organization;
import com.dev.backend.template.PhishingTemplate;
import com.dev.backend.user.User;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import lombok.Getter;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Campaign configuration and lifecycle. Callers must supply the authenticated user,
 * never an identity or role taken from an untrusted request body.
 * Persistence and deletion belong to the application layer.
 */
@Entity
@Table(name = "campaigns")
@Getter
public class Campaign {
    @Id
    @GeneratedValue
    private Long id;
    private String name;
    private Instant createdAt;
    @Enumerated(EnumType.STRING)
    private CampaignStatus status = CampaignStatus.DRAFT;
    private Instant completedAt;
    @ManyToOne(optional = false)
    @JoinColumn(name = "template_id", nullable = false)
    private PhishingTemplate template;
    @ManyToOne(optional = false)
    @JoinColumn(name = "created_by_id", nullable = false)
    private User createdBy;
    @ManyToOne(optional = false)
    @JoinColumn(name = "organization_id", nullable = false)
    private Organization organization;
    @ManyToOne(optional = false)
    @JoinColumn(name = "analyst_id", nullable = false)
    private User analyst;
    @ManyToMany
    @JoinTable(name = "campaign_targets",
            joinColumns = @JoinColumn(name = "campaign_id"),
            inverseJoinColumns = @JoinColumn(name = "user_id"))
    @OrderColumn(name = "target_order")
    private List<User> targets;

    protected Campaign() {
    }

    /** Creates a new draft whose identifier is assigned on persistence. */
    public Campaign(String name, PhishingTemplate template, User createdBy,
                    User analyst, List<User> targets) {
        CampaignAccess.requireValidCreator(createdBy);
        this.organization = createdBy.getOrganization();
        this.createdBy = createdBy;
        setConfiguration(name, template, analyst, targets);
        this.createdAt = Instant.now();
    }

    public Campaign(Long id, String name, PhishingTemplate template, User createdBy,
                    User analyst, List<User> targets) {
        CampaignAccess.requireValidCreator(createdBy);
        Objects.requireNonNull(id, "Campaign ID is required");
        this.organization = createdBy.getOrganization();
        this.id = id;
        this.createdBy = createdBy;
        setConfiguration(name, template, analyst, targets);
        this.createdAt = Instant.now();
    }

    // Hibernate replaces the collection on load; keep callers from mutating it directly.
    public List<User> getTargets() {
        return List.copyOf(targets);
    }

    // Old rows can predate tenant checks. Withhold inconsistent records until a manager repairs the draft.
    void requireSingleOrganization() {
        boolean everyoneBelongs = belongsToOrganization(template.getCreatedBy())
                && belongsToOrganization(createdBy)
                && belongsToOrganization(analyst)
                && targets.stream().allMatch(this::belongsToOrganization);
        if (!everyoneBelongs) {
            throw new ConflictException("Campaign " + id + " contains an invalid organization assignment");
        }
    }

    private boolean belongsToOrganization(User user) {
        return user != null && organization.equals(user.getOrganization());
    }

    public void update(User actor, String name, PhishingTemplate template, User analyst, List<User> targets) {
        CampaignAccess.requireManager(organization, actor);
        requireStatus(CampaignStatus.DRAFT);
        setConfiguration(name, template, analyst, targets);
    }

    public void start(User actor) {
        CampaignAccess.requireAssignedAnalyst(organization, analyst, actor);
        requireStatus(CampaignStatus.DRAFT, CampaignStatus.PAUSED);
        status = CampaignStatus.ACTIVE;
    }

    public void pause(User actor) {
        CampaignAccess.requireAssignedAnalyst(organization, analyst, actor);
        requireStatus(CampaignStatus.ACTIVE);
        status = CampaignStatus.PAUSED;
    }

    public void complete(User actor) {
        CampaignAccess.requireAssignedAnalyst(organization, analyst, actor);
        requireStatus(CampaignStatus.ACTIVE, CampaignStatus.PAUSED);
        completedAt = Instant.now();
        status = CampaignStatus.COMPLETED;
    }

    /** Checks eligibility only; the application performs the actual deletion. */
    public void requireDeletableBy(User actor) {
        CampaignAccess.requireManager(organization, actor);
        requireStatus(CampaignStatus.DRAFT);
    }

    /** Emails may be queued and sent only while the campaign is active. */
    void requireActive() {
        requireStatus(CampaignStatus.ACTIVE);
    }

    private void requireStatus(CampaignStatus... allowed) {
        for (CampaignStatus candidate : allowed) {
            if (status == candidate) {
                return;
            }
        }
        throw new ConflictException("Operation is not allowed while campaign is " + status);
    }

    private void setConfiguration(String name, PhishingTemplate template, User analyst, List<User> targets) {
        requireValidConfiguration(name, template, analyst);
        // Validate and copy before changing fields so failed updates leave the draft intact.
        List<User> targetCopy = List.copyOf(targets);
        for (User target : targetCopy) {
            CampaignAccess.requireSameOrganization(organization, target);
        }
        this.name = name;
        this.template = template;
        this.analyst = analyst;
        this.targets = new ArrayList<>(targetCopy);
    }

    private void requireValidConfiguration(String name, PhishingTemplate template, User analyst) {
        if (name == null || name.isBlank()) {
            throw new InvalidInputException("Campaign name is required");
        }
        Objects.requireNonNull(template, "Template is required");
        CampaignAccess.requireAssignableAnalyst(organization, analyst);
        Objects.requireNonNull(analyst.getId(), "Analyst ID is required");
    }
}

