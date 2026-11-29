package com.dev.backend.persuasion;

import com.dev.backend.campaign.Campaign;
import com.dev.backend.campaign.CampaignOutcome;
import com.dev.backend.campaign.CampaignResult;
import com.dev.backend.campaign.CampaignResultRepo;
import com.dev.backend.email.IncomingEmail;
import com.dev.backend.organization.Organization;
import com.dev.backend.template.PhishingTemplate;
import com.dev.backend.tracking.TrackingLinks;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Core module conflict case: a reply that arrives after the simulation already has a final outcome. */
class PersuasionReplyServiceTest {
    private static final Long RESULT_ID = 100L;

    private final Organization organization = new Organization(1L);
    private final Instant sentAt = Instant.parse("2026-11-11T10:00:00Z");
    private final Instant now = sentAt.plusSeconds(120);

    private final CampaignResultRepo results = mock(CampaignResultRepo.class);
    private final ReplyConversationRepo conversations = mock(ReplyConversationRepo.class);
    private final AiSettingsService aiSettings = mock(AiSettingsService.class);
    private final PersuasionReplyService service = new PersuasionReplyService(
            results, conversations, aiSettings, new TrackingLinks("http://localhost:8080"),
            Clock.fixed(now, ZoneOffset.UTC));

    @Test
    void keepsTheFailedOutcomeAndDoesNotAnswerAReplyAfterTheClick() {
        CampaignResult result = sentResult();
        result.recordClicked(sentAt.plusSeconds(60));
        when(aiSettings.settingsFor(1L)).thenReturn(new AiSettings("gemini-test", 3, 3));
        when(results.findById(RESULT_ID)).thenReturn(Optional.of(result));
        when(conversations.findByResult_Id(RESULT_ID)).thenReturn(Optional.empty());
        when(conversations.save(any())).thenAnswer(call -> call.getArgument(0));

        IncomingEmail lateReply = new IncomingEmail("thread-1", "<in-1>", "3@example.com", "Done, what next?");
        Optional<PreparedReply> prepared = service.recordReplyAndPrepare(RESULT_ID, lateReply);

        assertTrue(prepared.isEmpty(), "AI must not answer after the employee clicked the link");
        assertEquals(CampaignOutcome.FAILED, result.getOutcome());
    }

    private CampaignResult sentResult() {
        User manager = user(1L, UserRole.CYBERSECURITY_MANAGER);
        User analyst = user(2L, UserRole.CYBERSECURITY_ANALYST);
        User employee = user(3L, UserRole.EMPLOYEE);
        PhishingTemplate template = new PhishingTemplate(1L, "Template", null, "Reset your password",
                "<p>Reset now</p>", "https://training.example.com/landing", null, null, null, manager);
        Campaign campaign = new Campaign("Campaign", template, manager, analyst, List.of(employee));
        campaign.start(analyst);

        CampaignResult sent = new CampaignResult(campaign, employee);
        sent.queueDelivery("it-support@example.com", "tok-1", "http://localhost:8080/landing/tok-1");
        sent.beginDelivery(sentAt);
        sent.confirmDelivery("msg-1", "thread-1", sentAt);
        return sent;
    }

    private User user(Long id, UserRole role) {
        return new User(id, "Name", "Surname", id + "@example.com", null, null, null, role, organization);
    }
}
