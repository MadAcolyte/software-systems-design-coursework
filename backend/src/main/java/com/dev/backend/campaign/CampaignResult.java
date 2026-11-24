package com.dev.backend.campaign;

import com.dev.backend.email.OutgoingEmail;
import com.dev.backend.user.User;
import jakarta.persistence.*;
import lombok.Getter;

import java.time.Instant;
import java.util.Objects;

/** Per-participant observations; application callers own authorization and transactions. */
@Entity
@Table(name = "campaign_results", uniqueConstraints = @UniqueConstraint(
        name = "uq_campaign_result_target", columnNames = {"campaign_id", "target_id"}))
@Getter
public class CampaignResult {
    @Id
    @GeneratedValue
    private Long id;
    @Version
    private long version;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "campaign_id", nullable = false, updatable = false)
    private Campaign campaign;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "target_id", nullable = false, updatable = false)
    private User target;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ParticipantState state = ParticipantState.PENDING;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CampaignOutcome outcome = CampaignOutcome.UNDETERMINED;
    private Instant sentAt;
    private Instant openedAt;
    private Instant repliedAt;
    private Instant clickedAt;
    private Instant reportedAt;
    private Instant completedAt;

    // Null means this observation record has not been queued for sending.
    @Enumerated(EnumType.STRING)
    private DeliveryStatus deliveryStatus;
    private Instant deliveryStartedAt;
    private String gmailMessageId;
    private String gmailThreadId;
    @Column(unique = true)
    private String trackingToken;
    private String senderEmail;
    private String recipientEmail;
    private String emailSubject;
    @Lob
    private String emailBodyHtml;

    protected CampaignResult() {
    }

    public CampaignResult(Campaign campaign, User target) {
        this.campaign = Objects.requireNonNull(campaign, "Campaign is required");
        this.target = Objects.requireNonNull(target, "Target is required");
        validateOwnership();
        if (target.getId() == null || campaign.getTargets().stream()
                .noneMatch(user -> target.getId().equals(user.getId()))) {
            throw new IllegalArgumentException("Target must belong to the campaign target list");
        }
    }

    @PrePersist
    @PreUpdate
    private void validateOwnership() {
        if (campaign.getOrganization() == null
                || !campaign.getOrganization().equals(target.getOrganization())) {
            throw new IllegalArgumentException("Target must belong to the campaign organization");
        }
    }

    public void queueDelivery(String sender) {
        queueDelivery(sender, null, null);
    }

    /**
     * Captures the content so later user/template edits cannot change queued messages. When a tracking
     * link is given, the template's {@code {{link}}} placeholder is replaced with it so the click can
     * be attributed to this participant.
     */
    public void queueDelivery(String sender, String trackingToken, String trackingLink) {
        if (deliveryStatus != null || sentAt != null) {
            throw new IllegalStateException("Delivery has already been queued or sent");
        }
        campaign.requireActive();
        senderEmail = sender;
        recipientEmail = target.getEmail();
        emailSubject = campaign.getTemplate().getSubject();
        emailBodyHtml = applyTrackingLink(campaign.getTemplate().getBodyHtml(), trackingLink);
        this.trackingToken = trackingToken;
        deliveryStatus = DeliveryStatus.PENDING;
    }

    private static String applyTrackingLink(String bodyHtml, String trackingLink) {
        if (bodyHtml == null || trackingLink == null) {
            return bodyHtml;
        }
        return bodyHtml.replace("{{link}}", trackingLink);
    }

    /** The email captured by queueDelivery, unchanged by later user or template edits. */
    public OutgoingEmail toOutgoingEmail() {
        return new OutgoingEmail(senderEmail, recipientEmail, emailSubject, emailBodyHtml);
    }

    public void beginDelivery(Instant time) {
        if (deliveryStatus != DeliveryStatus.PENDING) {
            throw new IllegalStateException("Delivery is not pending");
        }
        campaign.requireActive();
        deliveryStartedAt = Objects.requireNonNull(time, "Attempt time is required");
        deliveryStatus = DeliveryStatus.PROCESSING;
    }

    /**
     * Records an already-started send even if the campaign was paused or completed in the meantime.
     * The thread ID (may be null) lets a later recipient reply be matched back to this participant.
     */
    public void confirmDelivery(String messageId, String threadId, Instant time) {
        if (messageId == null || messageId.isBlank()) {
            throw new IllegalArgumentException("Gmail message ID is required");
        }
        Objects.requireNonNull(time, "Send time is required");
        if (deliveryStatus == DeliveryStatus.SENT) {
            return;
        }
        if (deliveryStatus != DeliveryStatus.PROCESSING && deliveryStatus != DeliveryStatus.UNKNOWN) {
            throw new IllegalStateException("Delivery has not started");
        }
        gmailMessageId = messageId;
        gmailThreadId = threadId;
        deliveryStatus = DeliveryStatus.SENT;
        if (sentAt == null) {
            sentAt = time;
        }
        if (state == ParticipantState.PENDING) {
            state = ParticipantState.SENT;
        }
    }

    public void failDelivery(DeliveryStatus status) {
        if (status != DeliveryStatus.FAILED && status != DeliveryStatus.UNKNOWN) {
            throw new IllegalArgumentException("A failure status is required");
        }
        if (deliveryStatus == DeliveryStatus.PROCESSING) {
            deliveryStatus = status;
        }
    }

    public void recordOpened(Instant time) {
        if (!canObserve(time)) {
            return;
        }
        if (openedAt == null) {
            openedAt = time;
        }
    }

    /** The participant replied instead of clicking; engagement, not yet a detection. Outcome is unchanged. */
    public void recordReplied(Instant time) {
        if (!canObserve(time)) {
            return;
        }
        if (repliedAt == null) {
            repliedAt = time;
        }
    }

    public void recordClicked(Instant time) {
        if (!canObserve(time)) {
            return;
        }
        if (clickedAt == null) {
            clickedAt = time;
        }
        complete(CampaignOutcome.FAILED, time);
    }

    public void recordReported(Instant time) {
        if (!canObserve(time)) {
            return;
        }
        if (reportedAt == null) {
            reportedAt = time;
        }
        complete(CampaignOutcome.SUCCESSFUL_DETECTION, time);
    }

    /** True once a click or report has decided this participant's outcome; later actions cannot change it. */
    public boolean hasFinalOutcome() {
        return state == ParticipantState.COMPLETED;
    }

    /**
     * The target may see this result only when showing it cannot spoil a running simulation:
     * their own outcome is final, or the whole campaign has ended.
     */
    public boolean isVisibleToTarget() {
        return hasFinalOutcome() || campaign.getStatus() == CampaignStatus.COMPLETED;
    }

    /** Pausing stops sending, but participants can still react to delivered messages. */
    private boolean canObserve(Instant time) {
        Objects.requireNonNull(time, "Observation time is required");
        if (campaign.getStatus() == CampaignStatus.COMPLETED) {
            return false;
        }
        if (sentAt == null || time.isBefore(sentAt)) {
            throw new IllegalStateException("Observation requires an earlier delivery");
        }
        return true;
    }

    // First processed click/report wins, even if later evidence has an earlier timestamp.
    private void complete(CampaignOutcome finalOutcome, Instant time) {
        if (outcome != CampaignOutcome.UNDETERMINED) {
            return;
        }
        outcome = finalOutcome;
        state = ParticipantState.COMPLETED;
        completedAt = time;
    }
}
