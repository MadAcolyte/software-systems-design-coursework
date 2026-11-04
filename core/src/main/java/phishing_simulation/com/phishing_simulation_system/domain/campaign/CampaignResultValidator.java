package phishing_simulation.com.phishing_simulation_system.domain.campaign;

import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.training.TrainingAssignment;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** Validates simulation operations without changing entity state. */
final class CampaignResultValidator {
    private CampaignResultValidator() {}

    static void validateOwnership(CampaignResult result) {
        var organization = result.getOrganization();
        organization.requireSame(result.getCampaign().getOrganization());
        organization.requireSame(result.getTargetEmployee().getOrganization());
    }

    static void validateTrainingAssignment(User employee, TrainingAssignment assignment) {
        if (assignment != null && !assignment.getEmployee().sameIdentityAs(employee)) {
            throw new IllegalArgumentException("Assessment employee must match the training assignment");
        }
    }

    static void requireReadyToSend(CampaignResult result, Instant time) {
        Objects.requireNonNull(time, "Send time is required");
        if (result.getSentAt() != null) {
            throw new IllegalStateException("Simulation has already been sent");
        }
        var campaign = result.getCampaign();
        if (result.getState() != SimulationState.PENDING || campaign.getStatus() != CampaignStatus.ACTIVE) {
            throw new IllegalStateException("Only pending results in an active campaign can be sent");
        }
        if (time.isBefore(campaign.getCreatedAt())
                || result.getScheduledFor() != null && time.isBefore(result.getScheduledFor())) {
            throw new IllegalArgumentException("Cannot send before campaign creation or scheduled time");
        }
        if (!campaign.getSchedule().contains(time)) {
            throw new IllegalArgumentException("Send time is outside the campaign dates");
        }
        if (result.getTrainingAssignment() != null) {
            result.getTrainingAssignment().requireReadyForAssessment(time);
        }
    }

    /** Called after expiry is applied; an empty result allows the observation to proceed. */
    static Optional<CampaignResult.Decision> checkObservation(CampaignResult result, Instant time) {
        if (result.getState() == SimulationState.CANCELLED) {
            return rejected(EventDisposition.IGNORED, EventReason.CANCELLED);
        }
        if (result.getSentAt() == null) {
            return rejected(EventDisposition.IGNORED, EventReason.DELIVERY_NOT_CONFIRMED);
        }
        var campaign = result.getCampaign();
        if (time.isBefore(result.getSentAt()) || time.isBefore(campaign.getSchedule().getStartsAt())) {
            return rejected(EventDisposition.IGNORED, EventReason.BEFORE_START);
        }
        if (!time.isBefore(campaign.getSchedule().getEndsAt())) {
            return rejected(EventDisposition.LATE, EventReason.EXPIRED);
        }
        if (campaign.getStatus() != CampaignStatus.ACTIVE && campaign.getStatus() != CampaignStatus.PAUSED) {
            return rejected(EventDisposition.IGNORED, EventReason.CAMPAIGN_NOT_RUNNING);
        }
        if (result.getLastObservedAt() != null && time.isBefore(result.getLastObservedAt())) {
            throw new IllegalArgumentException("Use monotonically ordered backend observation times");
        }
        return Optional.empty();
    }

    static void validateClosureTime(CampaignResult result, Instant time) {
        if (time.isBefore(result.getCampaign().getCreatedAt())
                || result.getLastObservedAt() != null && time.isBefore(result.getLastObservedAt())) {
            throw new IllegalArgumentException("Closure precedes recorded simulation activity");
        }
    }

    private static Optional<CampaignResult.Decision> rejected(EventDisposition disposition, EventReason reason) {
        return Optional.of(new CampaignResult.Decision(disposition, reason));
    }
}
