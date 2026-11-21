package com.dev.backend.campaign;

import com.dev.backend.organization.Organization;
import com.dev.backend.template.PhishingTemplate;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CampaignSummaryTest {
    private final Organization organization = new Organization(1L);
    private final User manager = user(1L, UserRole.CYBERSECURITY_MANAGER);
    private final User analyst = user(2L, UserRole.CYBERSECURITY_ANALYST);
    private final User clicker = user(3L, UserRole.EMPLOYEE);
    private final User neverQueued = user(4L, UserRole.EMPLOYEE);
    private final Campaign campaign = new Campaign("Campaign", new PhishingTemplate(
            1L, "Template", null, null, null, null, null, null, null, manager),
            manager, analyst, List.of(clicker, neverQueued));
    private final Instant sent = Instant.parse("2026-11-11T10:00:00Z");

    @Test
    void countsOutcomesAndDeliveriesAndListsEveryTarget() {
        CampaignResult clickerResult = deliveredResult(clicker);
        clickerResult.recordClicked(sent.plusSeconds(1));

        CampaignSummary summary = CampaignSummary.of(campaign, List.of(clickerResult));

        assertEquals(2, summary.targeted());
        assertEquals(1, summary.outcomes().get(CampaignOutcome.FAILED));
        assertEquals(1, summary.outcomes().get(CampaignOutcome.UNDETERMINED));
        assertEquals(0, summary.outcomes().get(CampaignOutcome.SUCCESSFUL_DETECTION));
        assertEquals(1, summary.deliveries().get(DeliveryStatus.SENT));
        assertEquals(0, summary.deliveries().get(DeliveryStatus.PENDING));
        assertEquals(2, summary.participants().size());
    }

    @Test
    void showsATargetWithoutAResultAsPendingAndUnqueued() {
        CampaignSummary summary = CampaignSummary.of(campaign, List.of(deliveredResult(clicker)));

        CampaignSummary.Participant waiting = summary.participants().get(1);

        assertEquals(neverQueued.getEmail(), waiting.email());
        assertEquals(ParticipantState.PENDING, waiting.state());
        assertEquals(CampaignOutcome.UNDETERMINED, waiting.outcome());
        assertNull(waiting.delivery());
        assertNull(waiting.sentAt());
    }

    @Test
    void reportsZeroForEveryValueWhenNothingWasQueued() {
        CampaignSummary summary = CampaignSummary.of(campaign, List.of());

        assertEquals(2, summary.outcomes().get(CampaignOutcome.UNDETERMINED));
        assertEquals(DeliveryStatus.values().length, summary.deliveries().size());
        assertTrue(summary.deliveries().values().stream().allMatch(count -> count == 0));
    }

    private CampaignResult deliveredResult(User target) {
        campaign.start(analyst);
        CampaignResult result = new CampaignResult(campaign, target);
        result.queueDelivery("sender@example.com");
        result.beginDelivery(sent);
        result.confirmDelivery("gmail-message-id", "thread-id", sent);
        return result;
    }

    private User user(Long id, UserRole role) {
        return new User(id, "Name" + id, "Surname" + id, "user" + id + "@example.com",
                "hash", null, null, role, organization);
    }
}
