package com.dev.backend.campaign;

import com.dev.backend.error.ConflictException;
import com.dev.backend.error.InvalidInputException;
import com.dev.backend.error.NotFoundException;
import com.dev.backend.repository.CampaignRepo;
import com.dev.backend.repository.CampaignResultRepo;
import com.dev.backend.repository.GmailConnectionRepo;
import com.dev.backend.user.User;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class CampaignDeliveryService {
    private static final Duration PROCESSING_TIMEOUT = Duration.ofMinutes(5);

    private final CampaignRepo campaigns;
    private final CampaignResultRepo results;
    private final GmailConnectionRepo connections;

    public CampaignDeliveryService(CampaignRepo campaigns, CampaignResultRepo results, GmailConnectionRepo connections) {
        this.campaigns = campaigns;
        this.results = results;
        this.connections = connections;
    }

    /** Lists queued deliveries in any campaign state; unqueued observation records are omitted. */
    @Transactional(readOnly = true)
    public List<CampaignDeliveryRecord> getDeliveries(Long campaignId, User actor) {
        Campaign campaign = campaigns.findById(campaignId)
                .orElseThrow(() -> new NotFoundException("Campaign not found"));
        CampaignAccess.requireAssignedAnalyst(campaign.getOrganization(), campaign.getAnalyst(), actor);
        return results.findAllByCampaign_Id(campaignId).stream()
                .filter(result -> result.getDeliveryStatus() != null)
                .map(result -> new CampaignDeliveryRecord(result.getRecipientEmail(), result.getDeliveryStatus(),
                        result.getSentAt()))
                .toList();
    }

    /** Persists one job per participant. Repeated requests never requeue attempted deliveries. */
    @Transactional
    public void queueDeliveries(Long campaignId, User actor, String sender) {
        // Serialize requests for this campaign before checking existing participant records.
        Campaign campaign = campaigns.findLockedById(campaignId)
                .orElseThrow(() -> new NotFoundException("Campaign not found"));
        CampaignAccess.requireAssignedAnalyst(campaign.getOrganization(), campaign.getAnalyst(), actor);
        // Reject legacy cross-organization targets here with a 409, before CampaignResult's invariant guard.
        campaign.requireScopedConfiguration();
        campaign.requireActive();
        requireSender(sender);
        if (campaign.getTemplate().getSubject() == null || campaign.getTemplate().getBodyHtml() == null) {
            throw new InvalidInputException("Email subject and HTML body are required");
        }
        if (connections.findByOrganization_Id(campaign.getOrganization().getId()).isEmpty()) {
            throw new ConflictException("Organization has no Gmail connection");
        }
        queueParticipants(campaign, sender);
    }

    /** Commits the reservation before the worker performs any external request. */
    @Transactional
    public Optional<CampaignResult> claimNext() {
        markStaleDeliveriesUnknown();
        Optional<CampaignResult> next = results.findFirstByDeliveryStatusAndCampaign_StatusOrderById(
                DeliveryStatus.PENDING, CampaignStatus.ACTIVE);
        next.ifPresent(result -> result.beginDelivery(Instant.now()));
        return next;
    }

    @Transactional
    public void confirm(Long resultId, String messageId) {
        CampaignResult result = results.findForDeliveryById(resultId).orElseThrow();
        result.confirmDelivery(messageId, Instant.now());
    }

    @Transactional
    public void fail(Long resultId, DeliveryStatus status) {
        CampaignResult result = results.findForDeliveryById(resultId).orElseThrow();
        result.failDelivery(status);
    }

    private void queueParticipants(Campaign campaign, String sender) {
        Map<Long, CampaignResult> resultsByTarget = new HashMap<>();
        for (CampaignResult result : results.findAllByCampaign_Id(campaign.getId())) {
            resultsByTarget.put(result.getTarget().getId(), result);
        }
        for (User target : campaign.getTargets()) {
            Long targetId = target.getId();
            CampaignResult result = resultsByTarget.get(targetId);
            if (result == null) {
                result = new CampaignResult(campaign, target);
                resultsByTarget.put(targetId, result);
            }
            if (result.getDeliveryStatus() != null || result.getSentAt() != null) {
                continue;
            }
            result.queueDelivery(sender);
            results.save(result);
        }
    }

    private void markStaleDeliveriesUnknown() {
        // A crashed attempt may already have reached Gmail. Never retry it automatically.
        Instant cutoff = Instant.now().minus(PROCESSING_TIMEOUT);
        for (CampaignResult result : results.findAllByDeliveryStatusAndDeliveryStartedAtBefore(
                DeliveryStatus.PROCESSING, cutoff)) {
            result.failDelivery(DeliveryStatus.UNKNOWN);
        }
    }

    private void requireSender(String sender) {
        if (sender == null || sender.isBlank() || sender.contains("\r") || sender.contains("\n")) {
            throw new InvalidInputException("A valid sender is required");
        }
        try {
            InternetAddress address = new InternetAddress(sender, true);
            address.validate();
            if (address.isGroup()) {
                throw new InvalidInputException("A valid sender is required");
            }
        } catch (AddressException exception) {
            throw new InvalidInputException("A valid sender is required");
        }
    }
}
