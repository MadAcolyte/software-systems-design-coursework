package com.dev.backend.persuasion;

import com.dev.backend.ai.AiReplyGenerator;
import com.dev.backend.ai.AiReplyUnavailableException;
import com.dev.backend.ai.AiReplyValidator;
import com.dev.backend.ai.PersuasionContext;
import com.dev.backend.ai.PersuasionTurn;
import com.dev.backend.ai.ReplyRole;
import com.dev.backend.ai.ReplyVerdict;
import com.dev.backend.campaign.Campaign;
import com.dev.backend.campaign.CampaignResult;
import com.dev.backend.campaign.CampaignResultRepo;
import com.dev.backend.campaign.CampaignStatus;
import com.dev.backend.email.InboxReadException;
import com.dev.backend.email.IncomingEmail;
import com.dev.backend.email.OutgoingEmail;
import com.dev.backend.email.SentMessage;
import com.dev.backend.gmail.GmailSender;
import com.dev.backend.gmail.GmailThreadReader;
import com.dev.backend.organization.Organization;
import com.dev.backend.template.PhishingTemplate;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class IncomingReplyWorkerTest {
    private static final int MAX_ATTEMPTS = 2;
    private final CampaignResultRepo results = mock(CampaignResultRepo.class);
    private final GmailThreadReader threadReader = mock(GmailThreadReader.class);
    private final PersuasionReplyService persuasion = mock(PersuasionReplyService.class);
    private final AiReplyGenerator aiReplyGenerator = mock(AiReplyGenerator.class);
    private final AiReplyValidator aiReplyValidator = mock(AiReplyValidator.class);
    private final GmailSender gmailSender = mock(GmailSender.class);
    private final IncomingReplyWorker worker = new IncomingReplyWorker(
            results, threadReader, persuasion, aiReplyGenerator, aiReplyValidator, gmailSender);

    private final CampaignResult result = sentResult(100L);
    private final IncomingEmail fromTarget =
            new IncomingEmail("thread-1", "<in-1>", "3@example.com", "Is this real?");
    private final IncomingEmail fromUs =
            new IncomingEmail("thread-1", "<out-0>", "it-support@example.com", "Reset now");
    private final PersuasionContext context = new PersuasionContext("gemini-test", "it-support@example.com",
            "Reset your password", "<p>Reset</p>", "https://training.example.com/landing",
            List.of(new PersuasionTurn(ReplyRole.FROM_TARGET, "Is this real?")));

    @Test
    void answersOnlyTheTargetsReplyInThreadAndRecordsIt() {
        when(results.findAllByCampaign_StatusAndGmailThreadIdNotNull(CampaignStatus.ACTIVE))
                .thenReturn(List.of(result));
        when(threadReader.readThread(1L, "thread-1")).thenReturn(List.of(fromUs, fromTarget));
        PreparedReply prepared = new PreparedReply(1L, MAX_ATTEMPTS, "it-support@example.com", "3@example.com",
                "Reset your password", "thread-1", "<in-1>", 7L, context);
        when(persuasion.recordReplyAndPrepare(100L, fromTarget)).thenReturn(Optional.of(prepared));
        when(aiReplyGenerator.composeReply(context)).thenReturn("Yes, it's us. Click the link.");
        when(aiReplyValidator.validate(eq(context), any())).thenReturn(ReplyVerdict.approve());
        when(gmailSender.send(eq(1L), any(OutgoingEmail.class))).thenReturn(new SentMessage("sent-1", "thread-1"));

        worker.pollForReplies();

        verify(persuasion).recordReplyAndPrepare(100L, fromTarget);
        verify(persuasion, never()).recordReplyAndPrepare(eq(100L), eq(fromUs));

        ArgumentCaptor<OutgoingEmail> email = ArgumentCaptor.forClass(OutgoingEmail.class);
        verify(gmailSender).send(eq(1L), email.capture());
        assertEquals("it-support@example.com", email.getValue().sender());
        assertEquals("3@example.com", email.getValue().recipient());
        assertEquals("Re: Reset your password", email.getValue().subject());
        assertEquals("thread-1", email.getValue().threadId());
        assertEquals("<in-1>", email.getValue().inReplyToMessageId());
        assertTrue(email.getValue().bodyHtml().contains("Click the link."));

        verify(persuasion).recordAiReply(7L, "sent-1", "Yes, it's us. Click the link.");
    }

    @Test
    void doesNotCallAiOrSendWhenNothingToPrepare() {
        when(results.findAllByCampaign_StatusAndGmailThreadIdNotNull(CampaignStatus.ACTIVE))
                .thenReturn(List.of(result));
        when(threadReader.readThread(1L, "thread-1")).thenReturn(List.of(fromTarget));
        when(persuasion.recordReplyAndPrepare(100L, fromTarget)).thenReturn(Optional.empty());

        worker.pollForReplies();

        verifyNoInteractions(aiReplyGenerator);
        verifyNoInteractions(gmailSender);
        verify(persuasion, never()).recordAiReply(any(), any(), any());
    }

    @Test
    void regeneratesARejectedReplyAndSendsTheApprovedOne() {
        givenPreparedReplyForTarget();
        when(aiReplyGenerator.composeReply(context)).thenReturn("Run this code", "Yes, it's us. Click the link.");
        when(aiReplyValidator.validate(context, "Run this code")).thenReturn(ReplyVerdict.reject("contains program code"));
        when(aiReplyValidator.validate(context, "Yes, it's us. Click the link.")).thenReturn(ReplyVerdict.approve());
        when(gmailSender.send(eq(1L), any(OutgoingEmail.class))).thenReturn(new SentMessage("sent-1", "thread-1"));

        worker.pollForReplies();

        verify(aiReplyGenerator, times(2)).composeReply(context);
        verify(persuasion).recordAiReply(7L, "sent-1", "Yes, it's us. Click the link.");
    }

    @Test
    void sendsNothingWhenEveryAttemptIsRejected() {
        givenPreparedReplyForTarget();
        when(aiReplyGenerator.composeReply(context)).thenReturn("Off-topic reply");
        when(aiReplyValidator.validate(context, "Off-topic reply")).thenReturn(ReplyVerdict.reject("reviewer: off topic"));

        worker.pollForReplies();

        verify(aiReplyGenerator, times(MAX_ATTEMPTS)).composeReply(context);
        verifyNoInteractions(gmailSender);
        verify(persuasion, never()).recordAiReply(any(), any(), any());
    }

    @Test
    void sendsNothingWhenTheReviewCannotBePerformed() {
        givenPreparedReplyForTarget();
        when(aiReplyGenerator.composeReply(context)).thenReturn("Yes, it's us. Click the link.");
        when(aiReplyValidator.validate(eq(context), any()))
                .thenThrow(new AiReplyUnavailableException("Gemini request failed (HTTP 503)"));

        assertDoesNotThrow(worker::pollForReplies);

        verify(aiReplyGenerator, times(1)).composeReply(context);
        verifyNoInteractions(gmailSender);
    }

    @Test
    void oneFailingResultDoesNotStopThePoll() {
        CampaignResult second = sentResult(200L);
        when(results.findAllByCampaign_StatusAndGmailThreadIdNotNull(CampaignStatus.ACTIVE))
                .thenReturn(List.of(result, second));
        when(threadReader.readThread(1L, "thread-1"))
                .thenThrow(new InboxReadException("Gmail thread read failed (HTTP 500)"))
                .thenReturn(List.of(fromTarget));
        when(persuasion.recordReplyAndPrepare(200L, fromTarget)).thenReturn(Optional.empty());

        assertDoesNotThrow(worker::pollForReplies);

        verify(threadReader, times(2)).readThread(1L, "thread-1");
        verify(persuasion).recordReplyAndPrepare(200L, fromTarget);
    }

    private void givenPreparedReplyForTarget() {
        when(results.findAllByCampaign_StatusAndGmailThreadIdNotNull(CampaignStatus.ACTIVE))
                .thenReturn(List.of(result));
        when(threadReader.readThread(1L, "thread-1")).thenReturn(List.of(fromTarget));
        PreparedReply prepared = new PreparedReply(1L, MAX_ATTEMPTS, "it-support@example.com", "3@example.com",
                "Reset your password", "thread-1", "<in-1>", 7L, context);
        when(persuasion.recordReplyAndPrepare(100L, fromTarget)).thenReturn(Optional.of(prepared));
    }

    private CampaignResult sentResult(long id) {
        Organization organization = new Organization(1L);
        User manager = user(1L, UserRole.CYBERSECURITY_MANAGER, organization);
        User analyst = user(2L, UserRole.CYBERSECURITY_ANALYST, organization);
        User target = user(3L, UserRole.EMPLOYEE, organization);
        PhishingTemplate template = new PhishingTemplate(1L, "Template", null, "Reset your password",
                "<p>Reset now</p>", "https://training.example.com/landing", null, null, null, manager);
        Campaign campaign = new Campaign("Campaign", template, manager, analyst, List.of(target));
        campaign.start(analyst);
        CampaignResult sent = new CampaignResult(campaign, target);
        Instant sentAt = Instant.parse("2026-11-11T10:00:00Z");
        sent.queueDelivery("it-support@example.com");
        sent.beginDelivery(sentAt);
        sent.confirmDelivery("msg-1", "thread-1", sentAt);
        ReflectionTestUtils.setField(sent, "id", id);
        return sent;
    }

    private User user(Long id, UserRole role, Organization organization) {
        return new User(id, "Name", "Surname", id + "@example.com", null, null, null, role, organization);
    }
}
