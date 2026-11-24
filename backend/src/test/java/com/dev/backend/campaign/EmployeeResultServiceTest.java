package com.dev.backend.campaign;

import com.dev.backend.campaign.EmployeeResultService.EmployeeResult;
import com.dev.backend.organization.Organization;
import com.dev.backend.repository.CampaignResultRepo;
import com.dev.backend.template.PhishingTemplate;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EmployeeResultServiceTest {
    private final Organization organization = new Organization(1L);
    private final User manager = user(1L, UserRole.CYBERSECURITY_MANAGER);
    private final User analyst = user(2L, UserRole.CYBERSECURITY_ANALYST);
    private final User employee = user(3L, UserRole.EMPLOYEE);
    private final Instant sentAt = Instant.parse("2026-11-11T10:00:00Z");

    private final CampaignResultRepo repository = mock(CampaignResultRepo.class);
    private final EmployeeResultService service = new EmployeeResultService(repository);

    @Test
    void hidesUndecidedResultOfRunningCampaign() {
        givenResults(sentResult("Running"));

        assertTrue(service.listResults(employee).isEmpty());
    }

    @Test
    void showsReportedResultWhileCampaignStillRuns() {
        CampaignResult reported = sentResult("Reported");
        Instant reportedAt = sentAt.plusSeconds(60);
        reported.recordReported(reportedAt);
        givenResults(reported);

        List<EmployeeResult> listed = service.listResults(employee);

        assertEquals(1, listed.size());
        assertEquals("Reported", listed.get(0).campaignName());
        assertEquals(CampaignOutcome.SUCCESSFUL_DETECTION, listed.get(0).outcome());
        assertEquals(reportedAt, listed.get(0).decidedAt());
    }

    @Test
    void showsNoResponseOnceCampaignIsCompleted() {
        CampaignResult ignored = sentResult("Ended");
        ignored.getCampaign().complete(analyst);
        givenResults(ignored);

        List<EmployeeResult> listed = service.listResults(employee);

        assertEquals(1, listed.size());
        assertEquals(CampaignOutcome.UNDETERMINED, listed.get(0).outcome());
        assertEquals(ignored.getCampaign().getCompletedAt(), listed.get(0).decidedAt());
    }

    private void givenResults(CampaignResult... results) {
        when(repository.findAllByTarget_IdAndSentAtNotNullOrderBySentAtDesc(employee.getId()))
                .thenReturn(List.of(results));
    }

    private CampaignResult sentResult(String campaignName) {
        PhishingTemplate template = new PhishingTemplate(1L, "Template", null, "Subject",
                "<p>Body</p>", null, null, null, null, manager);
        Campaign campaign = new Campaign(campaignName, template, manager, analyst, List.of(employee));
        campaign.start(analyst);
        CampaignResult result = new CampaignResult(campaign, employee);
        result.queueDelivery("sender@example.com");
        result.beginDelivery(sentAt);
        result.confirmDelivery("msg-1", "thread-1", sentAt);
        return result;
    }

    private User user(Long id, UserRole role) {
        return new User(id, "Name", "Surname", id + "@example.com", null, null, null, role, organization);
    }
}
