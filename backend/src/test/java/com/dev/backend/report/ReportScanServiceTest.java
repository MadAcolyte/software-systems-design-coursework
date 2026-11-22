package com.dev.backend.report;

import com.dev.backend.campaign.Campaign;
import com.dev.backend.campaign.CampaignOutcome;
import com.dev.backend.campaign.CampaignResult;
import com.dev.backend.campaign.CampaignStatus;
import com.dev.backend.email.IncomingEmail;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ReportScanServiceTest {
    private static final String SUBJECT = "Action required: your password expires in 24 hours";
    private static final String REPORTER = "3@example.com";
    private final Organization organization = new Organization(1L);
    private final User manager = user(1L, UserRole.CYBERSECURITY_MANAGER);
    private final User analyst = user(2L, UserRole.CYBERSECURITY_ANALYST);
    private final User target = user(3L, UserRole.EMPLOYEE);
    private final Instant sentAt = Instant.parse("2026-11-11T10:00:00Z");
    private final Instant now = sentAt.plusSeconds(300);

    private final CampaignResultRepo results = mock(CampaignResultRepo.class);
    private final ReportScanService service =
            new ReportScanService(results, Clock.fixed(now, ZoneOffset.UTC));

    @Test
    void creditsDetectionWhenReporterAndSubjectMatchASentResult() {
        CampaignResult result = sentResult();
        when(results.findAllByCampaign_StatusAndRecipientEmailIgnoreCase(CampaignStatus.ACTIVE, REPORTER))
                .thenReturn(List.of(result));

        service.applyReport(report("---- Forwarded message ----\nSubject: " + SUBJECT + "\nHi, ..."));

        assertEquals(CampaignOutcome.SUCCESSFUL_DETECTION, result.getOutcome());
        assertEquals(now, result.getReportedAt());
    }

    @Test
    void ignoresReportWhenSubjectIsNotInTheBody() {
        CampaignResult result = sentResult();
        when(results.findAllByCampaign_StatusAndRecipientEmailIgnoreCase(CampaignStatus.ACTIVE, REPORTER))
                .thenReturn(List.of(result));

        service.applyReport(report("Forwarded something unrelated"));

        assertEquals(CampaignOutcome.UNDETERMINED, result.getOutcome());
    }

    @Test
    void ignoresResultThatWasNotYetSent() {
        CampaignResult notSent = new CampaignResult(campaign(), target);
        notSent.queueDelivery("it-support@example.com");
        when(results.findAllByCampaign_StatusAndRecipientEmailIgnoreCase(CampaignStatus.ACTIVE, REPORTER))
                .thenReturn(List.of(notSent));

        service.applyReport(report("Subject: " + SUBJECT));

        assertEquals(CampaignOutcome.UNDETERMINED, notSent.getOutcome());
    }

    @Test
    void ignoresReportWithoutSenderOrText() {
        service.applyReport(new IncomingEmail("t", "<r>", null, "Subject: " + SUBJECT));
        service.applyReport(new IncomingEmail("t", "<r>", REPORTER, null));
        verifyNoInteractions(results);
    }

    private IncomingEmail report(String body) {
        return new IncomingEmail("thread-x", "<report-1>", REPORTER, body);
    }

    private Campaign campaign() {
        Campaign campaign = new Campaign("Campaign", new PhishingTemplate(1L, "Template", null, SUBJECT,
                "<p>Reset now</p>", "https://training.example.com/landing", null, null, null, manager),
                manager, analyst, List.of(target));
        campaign.start(analyst);
        return campaign;
    }

    private CampaignResult sentResult() {
        CampaignResult result = new CampaignResult(campaign(), target);
        result.queueDelivery("it-support@example.com");
        result.beginDelivery(sentAt);
        result.confirmDelivery("msg-1", "thread-1", sentAt);
        return result;
    }

    private User user(Long id, UserRole role) {
        return new User(id, "Name", "Surname", id + "@example.com", null, null, null, role, organization);
    }
}
