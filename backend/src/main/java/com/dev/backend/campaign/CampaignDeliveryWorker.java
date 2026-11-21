package com.dev.backend.campaign;

import com.dev.backend.email.DeliveryOutcomeUnknownException;
import com.dev.backend.email.MessageNotSentException;
import com.dev.backend.email.SentMessage;
import com.dev.backend.gmail.GmailSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class CampaignDeliveryWorker {
    private static final Logger log = LoggerFactory.getLogger(CampaignDeliveryWorker.class);

    private final CampaignDeliveryService deliveries;
    private final GmailSender gmailSender;

    public CampaignDeliveryWorker(CampaignDeliveryService deliveries, GmailSender gmailSender) {
        this.deliveries = deliveries;
        this.gmailSender = gmailSender;
    }

    /** Processes at most one reserved delivery per scheduler tick. */
    @Scheduled(fixedDelayString = "${campaign.delivery-delay-ms:1000}")
    public void sendNext() {
        CampaignResult delivery = deliveries.claimNext().orElse(null);
        if (delivery == null) {
            return;
        }

        SentMessage sent;
        try {
            sent = gmailSender.send(delivery.getCampaign().getOrganization().getId(), delivery.toOutgoingEmail());
        } catch (MessageNotSentException exception) {
            // GmailSender messages never contain tokens or email content, so they are safe to log.
            log.warn("Delivery {} FAILED before reaching Gmail: {}", delivery.getId(), exception.getMessage());
            deliveries.fail(delivery.getId(), DeliveryStatus.FAILED);
            return;
        } catch (DeliveryOutcomeUnknownException exception) {
            log.warn("Delivery {} UNKNOWN: {}", delivery.getId(), exception.getMessage());
            deliveries.fail(delivery.getId(), DeliveryStatus.UNKNOWN);
            return;
        } catch (RuntimeException exception) {
            // Unexpected: Gmail may already have the message. Log only the type; its message is not sanitized.
            log.error("Delivery {} UNKNOWN after unexpected {}", delivery.getId(), exception.getClass().getName());
            deliveries.fail(delivery.getId(), DeliveryStatus.UNKNOWN);
            return;
        }

        // A persistence failure after sending must not be recorded as a failed send.
        deliveries.confirm(delivery.getId(), sent.messageId(), sent.threadId());
    }
}
