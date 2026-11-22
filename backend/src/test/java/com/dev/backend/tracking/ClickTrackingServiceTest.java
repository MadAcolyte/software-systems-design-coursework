package com.dev.backend.tracking;

import com.dev.backend.campaign.Campaign;
import com.dev.backend.campaign.CampaignOutcome;
import com.dev.backend.campaign.CampaignResult;
import com.dev.backend.organization.Organization;
import com.dev.backend.repository.CampaignResultRepo;
import com.dev.backend.template.PhishingTemplate;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ClickTrackingServiceTest {
    private final Organization organization = new Organization(1L);
    private final User manager = user(1L, UserRole.CYBERSECURITY_MANAGER);
    private final User analyst = user(2L, UserRole.CYBERSECURITY_ANALYST);
    private final User target = user(3L, UserRole.EMPLOYEE);
    private final Instant sentAt = Instant.parse("2026-11-11T10:00:00Z");
    private final Instant now = sentAt.plusSeconds(60);

    private final CampaignResultRepo results = mock(CampaignResultRepo.class);
    private final ClickTrackingService service =
            new ClickTrackingService(results, Clock.fixed(now, ZoneOffset.UTC));

    @Test
    void recordsClickForASentResult() {
        CampaignResult result = sentResult();
        when(results.findByTrackingToken("tok-1")).thenReturn(Optional.of(result));

        service.recordClick("tok-1");

        assertEquals(CampaignOutcome.FAILED, result.getOutcome());
        assertEquals(now, result.getClickedAt());
    }

    @Test
    void ignoresUnknownToken() {
        when(results.findByTrackingToken("missing")).thenReturn(Optional.empty());

        assertDoesNotThrow(() -> service.recordClick("missing"));
    }

    @Test
    void ignoresResultThatWasNotYetSent() {
        CampaignResult notSent = new CampaignResult(campaign(), target);
        notSent.queueDelivery("it-support@example.com", "tok-2", "http://localhost:8080/landing/tok-2");
        when(results.findByTrackingToken("tok-2")).thenReturn(Optional.of(notSent));

        assertDoesNotThrow(() -> service.recordClick("tok-2"));
        assertEquals(CampaignOutcome.UNDETERMINED, notSent.getOutcome());
    }

    private Campaign campaign() {
        Campaign campaign = new Campaign("Campaign", new PhishingTemplate(1L, "Template", null, "Subject",
                "<p>Body</p>", null, null, null, null, manager), manager, analyst, List.of(target));
        campaign.start(analyst);
        return campaign;
    }

    private CampaignResult sentResult() {
        CampaignResult result = new CampaignResult(campaign(), target);
        result.queueDelivery("it-support@example.com", "tok-1", "http://localhost:8080/landing/tok-1");
        result.beginDelivery(sentAt);
        result.confirmDelivery("msg-1", "thread-1", sentAt);
        return result;
    }

    private User user(Long id, UserRole role) {
        return new User(id, "Name", "Surname", id + "@example.com", null, null, null, role, organization);
    }
}
