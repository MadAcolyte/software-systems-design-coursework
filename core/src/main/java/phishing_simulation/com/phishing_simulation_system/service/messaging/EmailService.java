package phishing_simulation.com.phishing_simulation_system.service.messaging;

import phishing_simulation.com.phishing_simulation_system.domain.campaign.Campaign;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignResult;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignStatus;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.SimulationState;
import phishing_simulation.com.phishing_simulation_system.domain.repository.CampaignRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

public class EmailService {
    private final EmailSender sender;
    private final CampaignRepository repository;
    private final Clock clock;

    public EmailService(EmailSender sender, CampaignRepository repository, Clock clock) {
        this.sender = Objects.requireNonNull(sender, "Email sender is required");
        this.repository = Objects.requireNonNull(repository, "Campaign repository is required");
        this.clock = Objects.requireNonNull(clock, "Clock is required");
    }

    private static String requireSafeHeader(String value, String label) {
        if (value == null || value.isBlank() || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
            throw new IllegalArgumentException(label + " must be nonblank and single-line");
        }
        return value;
    }

    /**
     * Returns false when this simulation was already sent.
     */
    public boolean send(CampaignResult result) {
        return sendAt(Objects.requireNonNull(result, "Campaign result is required"), clock.instant());
    }

    /**
     * Sends pending recipients whose optional individual send time has arrived.
     */
    // Retained as a domain operation for integrations that are not wired into the UI yet.
    @SuppressWarnings("unused")
    public int sendDue(Campaign campaign) {
        return sendDueAt(campaign, clock.instant());
    }

    /**
     * Uses the scheduler's observation time for both eligibility checks and delivery.
     */
    public int sendDueAt(Campaign campaign, Instant now) {
        Objects.requireNonNull(campaign, "Campaign is required");
        Objects.requireNonNull(now, "Time is required");
        if (campaign.getStatus() != CampaignStatus.ACTIVE || !campaign.getSchedule().contains(now)) {
            return 0;
        }

        int sent = 0;
        for (CampaignResult result : campaign.getTargets()) {
            if (result.getState() == SimulationState.PENDING
                    && (result.getScheduledFor() == null || !now.isBefore(result.getScheduledFor()))) {
                if (sendAt(result, now)) {
                    sent++;
                }
            }
        }
        return sent;
    }

    private boolean sendAt(CampaignResult result, Instant now) {
        if (result.getSentAt() != null) {
            return false;
        }
        result.requireReadyToSend(now);

        Campaign campaign = result.getCampaign();
        String recipient = requireSafeHeader(result.getTargetEmployee().getEmail(), "Recipient");
        String subject = requireSafeHeader(campaign.getTemplate().getSubjectLine(), "Subject");
        String htmlBody = campaign.getTemplate().getBodyHtml();

        sender.send(recipient, subject, htmlBody);
        result.markSent(now);
        repository.save(campaign);
        return true;
    }
}
