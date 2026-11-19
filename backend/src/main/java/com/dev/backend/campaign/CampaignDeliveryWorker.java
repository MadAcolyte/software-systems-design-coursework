package com.dev.backend.campaign;

import com.dev.backend.gmail.GmailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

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
            messageId = gmailSender.send(delivery.getCampaign().getOrganization().getId(), delivery.getSenderEmail(),
                    delivery.getRecipientEmail(), delivery.getEmailSubject(), delivery.getEmailBodyHtml());
        } catch (RuntimeException exception) {
            deliveries.fail(delivery.getId(), failureStatus(exception));
            return;
        }

        // A persistence failure after sending must not be recorded as a failed send.
        deliveries.confirm(delivery.getId(), messageId);
    }

    private DeliveryStatus failureStatus(RuntimeException exception) {
        // GmailSender reports local rejections as 4xx; upstream I/O errors are wrapped as 502.
        if (exception instanceof ResponseStatusException error && error.getStatusCode().is4xxClientError()) {
            return DeliveryStatus.FAILED;
        }
        return DeliveryStatus.UNKNOWN;
    }
}
