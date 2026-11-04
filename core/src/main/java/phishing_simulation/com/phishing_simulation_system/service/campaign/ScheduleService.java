package phishing_simulation.com.phishing_simulation_system.service.campaign;

import phishing_simulation.com.phishing_simulation_system.service.messaging.EmailService;

import phishing_simulation.com.phishing_simulation_system.domain.campaign.Campaign;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignStatus;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/**
 * Legacy manual hook. Backend durable scheduling uses persisted authorized work.
 */
public class ScheduleService {
    private final CampaignService campaignService;
    private final EmailService emailService;
    private final Clock clock;

    public ScheduleService(CampaignService campaignService, EmailService emailService, Clock clock) {
        this.campaignService = Objects.requireNonNull(campaignService, "Campaign service is required");
        this.emailService = Objects.requireNonNull(emailService, "Email service is required");
        this.clock = Objects.requireNonNull(clock, "Clock is required");
    }

    /**
     * Runs one scheduling check; returns the number of simulation emails sent.
     */
    // Retained as a domain operation for integrations that are not wired into the UI yet.
    @SuppressWarnings("unused")
    public int process(Campaign campaign) {
        Objects.requireNonNull(campaign, "Campaign is required");
        Instant now = clock.instant();
        CampaignStatus status = campaign.getStatus();

        if (status == CampaignStatus.COMPLETED) {
            return 0;
        }
        if (!now.isBefore(campaign.getSchedule().getEndsAt())) {
            if (status == CampaignStatus.ACTIVE || status == CampaignStatus.PAUSED) {
                campaignService.completeAt(campaign, now);
            }
            if (status == CampaignStatus.DRAFT) campaignService.expireDraftAt(campaign, now);
            return 0;
        }
        if (now.isBefore(campaign.getSchedule().getStartsAt()) || status == CampaignStatus.PAUSED) {
            return 0;
        }
        if (status != CampaignStatus.ACTIVE) return 0;
        return emailService.sendDueAt(campaign, now);
    }
}
