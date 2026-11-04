package phishing_simulation.com.phishing_simulation_system.domain.campaign;

import phishing_simulation.com.phishing_simulation_system.domain.identity.Organization;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Campaign rules checked before changing entity state. */
final class CampaignValidator {
    private CampaignValidator() {}

    static void validateDetails(String name, PhishingTemplate template, User manager, User analyst,
                                CampaignSchedule schedule, Instant createdAt) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Campaign name is required");
        }
        Objects.requireNonNull(template, "Template is required");
        Objects.requireNonNull(manager, "Manager is required");
        Objects.requireNonNull(analyst, "Analyst is required");
        validateOwnership(manager.getOrganization(), manager, analyst, template);
        Objects.requireNonNull(schedule, "Schedule is required");
        Objects.requireNonNull(createdAt, "Creation time is required");
        if (schedule.getStartsAt().isBefore(createdAt)) {
            throw new IllegalArgumentException("Campaign cannot start before its creation");
        }
    }

    static void validateOwnership(Organization organization, User manager, User analyst,
                                  PhishingTemplate template) {
        Objects.requireNonNull(organization, "Organization is required").requireSame(manager.getOrganization());
        organization.requireSame(analyst.getOrganization());
        organization.requireSame(template.getOrganization());
    }

    static void validateTarget(Campaign campaign, User employee, Instant scheduledFor) {
        requireDraft(campaign, "Targets can only be added to a draft campaign");
        validateTargetDetails(campaign.getOrganization(), campaign.getSchedule(), employee, scheduledFor,
                campaign.getTargets().stream().map(CampaignResult::getTargetEmployee).toList());
    }

    private static void validateTargetDetails(Organization organization, CampaignSchedule schedule,
                                              User employee, Instant scheduledFor, List<User> employees) {
        Objects.requireNonNull(employee, "Employee is required");
        organization.requireSame(employee.getOrganization());
        if (employees.stream().anyMatch(existing -> existing.sameIdentityAs(employee))) {
            throw new IllegalArgumentException("Employee is already assigned to this campaign");
        }
        if (scheduledFor != null && !schedule.contains(scheduledFor)) {
            throw new IllegalArgumentException("Target send time must be within the campaign dates");
        }
    }

    static void validateDraftUpdate(Campaign campaign, String name, PhishingTemplate template, User analyst,
                                    CampaignSchedule schedule, List<User> employees) {
        requireDraft(campaign, "Only draft campaigns can be edited");
        validateDetails(name, template, campaign.getManager(), analyst, schedule, campaign.getCreatedAt());
        if (employees == null || employees.isEmpty()) {
            throw new IllegalArgumentException("Select at least one employee");
        }
        List<User> validatedEmployees = new ArrayList<>();
        for (User employee : employees) {
            validateTargetDetails(campaign.getManager().getOrganization(), schedule, employee,
                    schedule.getStartsAt(), validatedEmployees);
            validatedEmployees.add(employee);
        }
    }

    static void validateStart(Campaign campaign) {
        if (campaign.getStatus() != CampaignStatus.DRAFT && campaign.getStatus() != CampaignStatus.PAUSED) {
            throw new IllegalStateException("Only draft or paused campaigns can start");
        }
        if (campaign.getTargets().isEmpty()) {
            throw new IllegalStateException("Select at least one employee before starting");
        }
    }

    static void validatePause(Campaign campaign) {
        if (campaign.getStatus() != CampaignStatus.ACTIVE) {
            throw new IllegalStateException("Only active campaigns can pause");
        }
    }

    static void validateCompletion(Campaign campaign) {
        if (campaign.getStatus() != CampaignStatus.ACTIVE && campaign.getStatus() != CampaignStatus.PAUSED) {
            throw new IllegalStateException("Only active or paused campaigns can complete");
        }
    }

    private static void requireDraft(Campaign campaign, String message) {
        if (campaign.getStatus() != CampaignStatus.DRAFT) {
            throw new IllegalStateException(message);
        }
    }
}
