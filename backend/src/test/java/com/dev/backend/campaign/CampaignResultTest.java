package com.dev.backend.campaign;

import com.dev.backend.organization.Organization;
import com.dev.backend.template.PhishingTemplate;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class CampaignResultTest {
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
        assertEquals(CampaignState.COMPLETED, result.getState());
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
        assertThrows(IllegalStateException.class, () -> result.markSent(sent));
        assertThrows(IllegalStateException.class, () -> result.recordClicked(sent));
        campaign.start(analyst);
        campaign.pause(analyst);
        assertThrows(IllegalStateException.class, () -> result.markSent(sent));
        campaign.start(analyst);
        result.markSent(sent);
        result.markSent(sent.plusSeconds(1));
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

    private void send() {
        campaign.start(analyst);
        result.markSent(sent);
    }

    private static User user(Long id, UserRole role, Organization organization) {
        return new User(id, "Name", "Surname", "email", "hash", null, null, role, organization);
    }
}
