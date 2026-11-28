package com.dev.backend.persuasion;

import com.dev.backend.ai.PersuasionContext;
import com.dev.backend.ai.ReplyRole;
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
import org.junit.jupiter.api.BeforeEach;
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

class PersuasionReplyServiceTest {
    private static final Long RESULT_ID = 100L;
    private final Organization organization = new Organization(1L);
    private final User manager = user(1L, UserRole.CYBERSECURITY_MANAGER);
    private final User analyst = user(2L, UserRole.CYBERSECURITY_ANALYST);
    private final User target = user(3L, UserRole.EMPLOYEE);
    private final Instant sentAt = Instant.parse("2026-11-11T10:00:00Z");
    private final Instant now = sentAt.plusSeconds(120);

    private final CampaignResultRepo results = mock(CampaignResultRepo.class);
    private final ReplyConversationRepo conversations = mock(ReplyConversationRepo.class);
    private final AiSettingsService aiSettings = mock(AiSettingsService.class);
    private final PersuasionReplyService service = new PersuasionReplyService(
            results, conversations, aiSettings, new TrackingLinks("http://localhost:8080"),
            Clock.fixed(now, ZoneOffset.UTC));
    private final CampaignResult result = sentResult("https://training.example.com/landing");

    @BeforeEach
    void organizationUsesItsOwnSettings() {
        when(aiSettings.settingsFor(1L)).thenReturn(new AiSettings("gemini-org-1", 3, 4));
    }

    @Test
    void recordsReplyAndBuildsContextWhenUnderCap() {
        when(results.findById(RESULT_ID)).thenReturn(Optional.of(result));
        when(conversations.findByResult_Id(RESULT_ID)).thenReturn(Optional.empty());
        when(conversations.save(any())).thenAnswer(call -> call.getArgument(0));

        Optional<PreparedReply> prepared =
                service.recordReplyAndPrepare(RESULT_ID, reply("<in-1>", "Is this real?"));

        assertTrue(prepared.isPresent());
        PreparedReply reply = prepared.get();
        assertEquals(1L, reply.organizationId());
        assertEquals(4, reply.maxGenerationAttempts());
        assertEquals("it-support@example.com", reply.sender());
        assertEquals("3@example.com", reply.recipient());
        assertEquals("Reset your password", reply.subject());
        assertEquals("thread-1", reply.threadId());
        assertEquals("<in-1>", reply.inReplyToMessageId());

        PersuasionContext context = reply.context();
        assertEquals("gemini-org-1", context.model());
        assertEquals("it-support@example.com", context.personaName());
        assertEquals("http://localhost:8080/landing/tok-1", context.trainingLink());
        assertEquals(1, context.history().size());
        assertEquals(ReplyRole.FROM_TARGET, context.history().get(0).role());
        assertEquals("Is this real?", context.history().get(0).text());
        assertEquals(now, result.getRepliedAt());
    }

    @Test
    void skipsWhenIncomingAlreadyRecorded() {
        ReplyConversation conversation = new ReplyConversation(result);
        conversation.recordTargetMessage("<in-1>", "Is this real?", sentAt.plusSeconds(10));
        when(results.findById(RESULT_ID)).thenReturn(Optional.of(result));
        when(conversations.findByResult_Id(RESULT_ID)).thenReturn(Optional.of(conversation));

        assertTrue(service.recordReplyAndPrepare(RESULT_ID, reply("<in-1>", "again")).isEmpty());
        assertEquals(1, conversation.getTurns().size());
    }

    @Test
    void recordsTargetButDoesNotAnswerWhenCapReached() {
        when(aiSettings.settingsFor(1L)).thenReturn(new AiSettings("gemini-org-1", 1, 4));
        ReplyConversation conversation = new ReplyConversation(result);
        conversation.recordAiReply("ai-1", "Please click", sentAt.plusSeconds(5));
        when(results.findById(RESULT_ID)).thenReturn(Optional.of(result));
        when(conversations.findByResult_Id(RESULT_ID)).thenReturn(Optional.of(conversation));
        when(conversations.save(any())).thenAnswer(call -> call.getArgument(0));

        assertTrue(service.recordReplyAndPrepare(RESULT_ID, reply("<in-2>", "still unsure")).isEmpty());
        assertEquals(2, conversation.getTurns().size());
        assertEquals(now, result.getRepliedAt());
    }

    @Test
    void recordsTargetButDoesNotAnswerAfterReport() {
        result.recordReported(sentAt.plusSeconds(60));
        ReplyConversation conversation = new ReplyConversation(result);
        when(results.findById(RESULT_ID)).thenReturn(Optional.of(result));
        when(conversations.findByResult_Id(RESULT_ID)).thenReturn(Optional.of(conversation));
        when(conversations.save(any())).thenAnswer(call -> call.getArgument(0));

        assertTrue(service.recordReplyAndPrepare(RESULT_ID, reply("<in-1>", "I reported this")).isEmpty());
        assertEquals(1, conversation.getTurns().size());
        assertEquals(CampaignOutcome.SUCCESSFUL_DETECTION, result.getOutcome());
    }

    @Test
    void doesNotAnswerAfterClick() {
        result.recordClicked(sentAt.plusSeconds(60));
        when(results.findById(RESULT_ID)).thenReturn(Optional.of(result));
        when(conversations.findByResult_Id(RESULT_ID)).thenReturn(Optional.empty());
        when(conversations.save(any())).thenAnswer(call -> call.getArgument(0));

        assertTrue(service.recordReplyAndPrepare(RESULT_ID, reply("<in-1>", "Done, what next?")).isEmpty());
        assertEquals(CampaignOutcome.FAILED, result.getOutcome());
    }

    @Test
    void skipsWhenResultHasNoTrackingToken() {
        PhishingTemplate template = new PhishingTemplate(1L, "Template", null, "Reset your password",
                "<p>Reset now</p>", null, null, null, null, manager);
        Campaign campaign = new Campaign("Campaign", template, manager, analyst, List.of(target));
        campaign.start(analyst);
        CampaignResult noToken = new CampaignResult(campaign, target);
        noToken.queueDelivery("it-support@example.com"); // legacy queue without a tracking token
        noToken.beginDelivery(sentAt);
        noToken.confirmDelivery("msg-1", "thread-1", sentAt);
        when(results.findById(RESULT_ID)).thenReturn(Optional.of(noToken));
        when(conversations.findByResult_Id(RESULT_ID)).thenReturn(Optional.empty());
        when(conversations.save(any())).thenAnswer(call -> call.getArgument(0));

        assertTrue(service.recordReplyAndPrepare(RESULT_ID, reply("<in-1>", "hello")).isEmpty());
    }

    @Test
    void recordAiReplyAppendsAiTurn() {
        ReplyConversation conversation = new ReplyConversation(result);
        conversation.recordTargetMessage("<in-1>", "Is this real?", sentAt.plusSeconds(10));
        when(conversations.findById(7L)).thenReturn(Optional.of(conversation));

        service.recordAiReply(7L, "sent-1", "Yes, click the link.");

        assertEquals(2, conversation.getTurns().size());
        assertEquals(ReplyRole.FROM_AI, conversation.getTurns().get(1).getRole());
        assertEquals("Yes, click the link.", conversation.getTurns().get(1).getText());
    }

    private CampaignResult sentResult(String landingUrl) {
        PhishingTemplate template = new PhishingTemplate(1L, "Template", null, "Reset your password",
                "<p>Reset now</p>", landingUrl, null, null, null, manager);
        Campaign campaign = new Campaign("Campaign", template, manager, analyst, List.of(target));
        campaign.start(analyst);
        CampaignResult sent = new CampaignResult(campaign, target);
        sent.queueDelivery("it-support@example.com", "tok-1", "http://localhost:8080/landing/tok-1");
        sent.beginDelivery(sentAt);
        sent.confirmDelivery("msg-1", "thread-1", sentAt);
        return sent;
    }

    private IncomingEmail reply(String rfcMessageId, String text) {
        return new IncomingEmail("thread-1", rfcMessageId, "3@example.com", text);
    }

    private User user(Long id, UserRole role) {
        return new User(id, "Name", "Surname", id + "@example.com", null, null, null, role, organization);
    }
}
