package com.dev.backend.campaign;

import com.dev.backend.email.EmailAddresses;
import com.dev.backend.error.ConflictException;
import com.dev.backend.error.InvalidInputException;
import com.dev.backend.error.NotFoundException;
import com.dev.backend.gmail.GmailConnectionPurpose;
import com.dev.backend.repository.CampaignRepo;
import com.dev.backend.repository.CampaignResultRepo;
import com.dev.backend.repository.GmailConnectionRepo;
import com.dev.backend.tracking.TrackingLinks;
import com.dev.backend.user.User;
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
    private final TrackingLinks trackingLinks;

    public CampaignDeliveryService(CampaignRepo campaigns, CampaignResultRepo results,
                                   GmailConnectionRepo connections, TrackingLinks trackingLinks) {
        this.campaigns = campaigns;
        this.results = results;
        this.connections = connections;
        this.trackingLinks = trackingLinks;
    }

    /** Lists queued deliveries in any campaign state; unqueued observation records are omitted. */
    @Transactional(readOnly = true)
    public List<CampaignDeliveryRecord> getDeliveries(Long campaignId, User actor) {
        Campaign campaign = campaigns.findById(campaignId)
                .orElseThrow(() -> new NotFoundException("Campaign not found"));
        CampaignAccess.requireAssignedAnalyst(campaign.getOrganization(), campaign.getAnalyst(), actor);

        return results.findAllByCampaign_Id(campaignId).stream()
                .filter(CampaignDeliveryService::isQueued)
                .map(CampaignDeliveryService::toRecord)
                .toList();
    }

    /** Persists one job per participant. Repeated requests never requeue attempted deliveries. */
    @Transactional
    public void queueDeliveries(Long campaignId, User actor, String sender) {
        // Serialize requests for this campaign before checking existing participant records.
        Campaign campaign = campaigns.findLockedById(campaignId)
                .orElseThrow(() -> new NotFoundException("Campaign not found"));
        CampaignAccess.requireAssignedAnalyst(campaign.getOrganization(), campaign.getAnalyst(), actor);

        requireReadyToQueue(campaign, sender);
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
    public void confirm(Long resultId, String messageId, String threadId) {
        CampaignResult result = results.findForDeliveryById(resultId).orElseThrow();
        result.confirmDelivery(messageId, threadId, Instant.now());
    }

    @Transactional
    public void fail(Long resultId, DeliveryStatus status) {
        CampaignResult result = results.findForDeliveryById(resultId).orElseThrow();
        result.failDelivery(status);
    }

    private void requireReadyToQueue(Campaign campaign, String sender) {
        // Reject legacy cross-organization targets here with a 409, before CampaignResult's invariant guard.
        campaign.requireSingleOrganization();
        campaign.requireActive();
        requireSender(sender);
        requireTemplateContent(campaign);
        requireGmailConnection(campaign);
    }

    private void requireTemplateContent(Campaign campaign) {
        if (campaign.getTemplate().getSubject() == null || campaign.getTemplate().getBodyHtml() == null) {
            throw new InvalidInputException("Email subject and HTML body are required");
        }
    }

    private void requireGmailConnection(Campaign campaign) {
        if (connections.findByOrganization_IdAndPurpose(
                campaign.getOrganization().getId(), GmailConnectionPurpose.SENDER).isEmpty()) {
            throw new ConflictException("Organization has no Gmail connection");
        }
    }

    private void queueParticipants(Campaign campaign, String sender) {
        Map<Long, CampaignResult> resultsByTarget = existingResultsByTarget(campaign);

        for (User target : campaign.getTargets()) {
            // Reusing the map entry also covers a target that appears twice in the list.
            CampaignResult result = resultsByTarget.computeIfAbsent(
                    target.getId(), id -> new CampaignResult(campaign, target));
            if (wasAlreadyAttempted(result)) {
                continue;
            }
            String token = trackingLinks.newToken();
            result.queueDelivery(sender, token, trackingLinks.linkForToken(token));
            results.save(result);
        }
    }

    private Map<Long, CampaignResult> existingResultsByTarget(Campaign campaign) {
        Map<Long, CampaignResult> byTarget = new HashMap<>();
        for (CampaignResult result : results.findAllByCampaign_Id(campaign.getId())) {
            byTarget.put(result.getTarget().getId(), result);
        }
        return byTarget;
    }

    private static boolean wasAlreadyAttempted(CampaignResult result) {
        return result.getDeliveryStatus() != null || result.getSentAt() != null;
    }

    private static boolean isQueued(CampaignResult result) {
        return result.getDeliveryStatus() != null;
    }

    private static CampaignDeliveryRecord toRecord(CampaignResult result) {
        return new CampaignDeliveryRecord(result.getRecipientEmail(), result.getDeliveryStatus(), result.getSentAt());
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
        if (!EmailAddresses.isValidSingle(sender)) {
            throw new InvalidInputException("A valid sender is required");
        }
    }
}
