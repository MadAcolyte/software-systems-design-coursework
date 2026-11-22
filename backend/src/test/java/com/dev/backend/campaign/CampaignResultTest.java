package com.dev.backend.campaign;

import com.dev.backend.error.ConflictException;
import com.dev.backend.organization.Organization;
import com.dev.backend.template.PhishingTemplate;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class CampaignResultTest {
    private static final String SENDER = "sender@example.com";
    private final Organization organization = new Organization(1L);
    private final User manager = user(1L, UserRole.CYBERSECURITY_MANAGER, organization);
    private final User analyst = user(2L, UserRole.CYBERSECURITY_ANALYST, organization);
    private final Campaign campaign = new Campaign("Campaign", new PhishingTemplate(
            1L, "Template", null, null, null, null, null, null, null, manager),
            manager, analyst, List.of(analyst));
    private final CampaignResult result = new CampaignResult(campaign, analyst);
    private final Instant sent = Instant.parse("2026-11-11T10:00:00Z");

    @Test
    void firstClickWinsAndDuplicateDoesNotReplaceTimestamp() {
        send();
        result.recordOpened(sent.plusSeconds(1));
        result.recordClicked(sent.plusSeconds(2));
        result.recordClicked(sent.plusSeconds(3));
        result.recordReported(sent.plusSeconds(4));
        assertEquals(CampaignOutcome.FAILED, result.getOutcome());
        assertEquals(ParticipantState.COMPLETED, result.getState());
        assertEquals(sent.plusSeconds(2), result.getClickedAt());
        assertEquals(sent.plusSeconds(2), result.getCompletedAt());
        assertEquals(sent.plusSeconds(4), result.getReportedAt());
    }

    @Test
    void reportDuringPauseWinsOverLaterProcessedClick() {
        send();
        campaign.pause(analyst);
        result.recordReported(sent.plusSeconds(3));
        result.recordClicked(sent.plusSeconds(1));
        assertEquals(CampaignOutcome.SUCCESSFUL_DETECTION, result.getOutcome());
        assertEquals(sent.plusSeconds(3), result.getCompletedAt());
    }

    @Test
    void completedCampaignIgnoresAllNewEvidence() {
        send();
        campaign.complete(analyst);
        result.recordOpened(sent.plusSeconds(1));
        result.recordClicked(sent.plusSeconds(2));
        result.recordReported(sent.plusSeconds(3));
        assertNull(result.getOpenedAt());
        assertNull(result.getClickedAt());
        assertNull(result.getReportedAt());
        assertEquals(CampaignOutcome.UNDETERMINED, result.getOutcome());
    }

    @Test
    void deliveryAndObservationGuardInvalidTransitions() {
        assertThrows(ConflictException.class, () -> result.queueDelivery(SENDER));
        assertThrows(IllegalStateException.class, () -> result.recordClicked(sent));
        campaign.start(analyst);
        campaign.pause(analyst);
        assertThrows(ConflictException.class, () -> result.queueDelivery(SENDER));
        campaign.start(analyst);
        deliver();
        result.confirmDelivery("gmail-message-id", "thread-id", sent.plusSeconds(1));
        assertEquals(sent, result.getSentAt());
        assertThrows(IllegalStateException.class, () -> result.recordReported(sent.minusSeconds(1)));
        assertThrows(NullPointerException.class, () -> result.recordOpened(null));
    }

    @Test
    void rejectsForeignOrganizationAndNonParticipant() {
        assertThrows(IllegalArgumentException.class, () -> new CampaignResult(campaign,
                user(2L, UserRole.CYBERSECURITY_ANALYST, new Organization(2L))));
        assertThrows(IllegalArgumentException.class, () -> new CampaignResult(campaign, manager));
    }

    @Test
    void queueDeliverySubstitutesLinkPlaceholderAndKeepsTrackingToken() {
        Campaign linked = new Campaign("Linked", new PhishingTemplate(2L, "Template", null, "Subject",
                "<a href=\"{{link}}\">reset</a>", null, null, null, null, manager),
                manager, analyst, List.of(analyst));
        linked.start(analyst);
        CampaignResult linkedResult = new CampaignResult(linked, analyst);

        linkedResult.queueDelivery(SENDER, "tok-9", "https://host/landing/tok-9");

        assertEquals("<a href=\"https://host/landing/tok-9\">reset</a>", linkedResult.toOutgoingEmail().bodyHtml());
        assertEquals("tok-9", linkedResult.getTrackingToken());
    }

    private void send() {
        campaign.start(analyst);
        deliver();
    }

    // The same queue -> begin -> confirm path the delivery worker uses.
    private void deliver() {
        result.queueDelivery(SENDER);
        result.beginDelivery(sent);
        result.confirmDelivery("gmail-message-id", "thread-id", sent);
    }

    private static User user(Long id, UserRole role, Organization organization) {
        return new User(id, "Name", "Surname", "email", "hash", null, null, role, organization);
    }
}
