package com.dev.backend.campaign;

import com.dev.backend.email.MessageNotSentException;
import com.dev.backend.gmail.GmailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class CampaignDeliveryWorker {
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

        String messageId;
        try {
            messageId = gmailSender.send(delivery.getCampaign().getOrganization().getId(), delivery.toOutgoingEmail());
        } catch (MessageNotSentException exception) {
            deliveries.fail(delivery.getId(), DeliveryStatus.FAILED);
            return;
        } catch (RuntimeException exception) {
            // DeliveryOutcomeUnknownException or anything unexpected: Gmail may already have the message.
            deliveries.fail(delivery.getId(), DeliveryStatus.UNKNOWN);
            return;
        }

        // A persistence failure after sending must not be recorded as a failed send.
        deliveries.confirm(delivery.getId(), messageId);
    }
}
