package com.dev.backend.persuasion;

import com.dev.backend.ai.AiReplyGenerator;
import com.dev.backend.ai.AiReplyValidator;
import com.dev.backend.ai.PersuasionContext;
import com.dev.backend.ai.PersuasionTurn;
import com.dev.backend.ai.ReplyRole;
import com.dev.backend.ai.ReplyVerdict;
import com.dev.backend.campaign.Campaign;
import com.dev.backend.campaign.CampaignResult;
import com.dev.backend.campaign.CampaignResultRepo;
import com.dev.backend.campaign.CampaignStatus;
import com.dev.backend.email.IncomingEmail;
import com.dev.backend.email.OutgoingEmail;
import com.dev.backend.email.SentMessage;
import com.dev.backend.gmail.GmailSender;
import com.dev.backend.gmail.GmailThreadReader;
import com.dev.backend.organization.Organization;
import com.dev.backend.template.PhishingTemplate;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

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

/** Core module: an employee replies to the phishing email and the AI answers in the same thread. */
class IncomingReplyWorkerTest {
    private static final long RESULT_ID = 100L;
    private static final long CONVERSATION_ID = 7L;
    private static final int MAX_ATTEMPTS = 2;

    private final CampaignResultRepo results = mock(CampaignResultRepo.class);
    private final GmailThreadReader threadReader = mock(GmailThreadReader.class);
    private final PersuasionReplyService persuasion = mock(PersuasionReplyService.class);
    private final AiReplyGenerator aiReplyGenerator = mock(AiReplyGenerator.class);
    private final AiReplyValidator aiReplyValidator = mock(AiReplyValidator.class);
    private final GmailSender gmailSender = mock(GmailSender.class);
    private final IncomingReplyWorker worker = new IncomingReplyWorker(
            results, threadReader, persuasion, aiReplyGenerator, aiReplyValidator, gmailSender);

    private final IncomingEmail employeeReply =
            new IncomingEmail("thread-1", "<in-1>", "3@example.com", "Is this real?");
    private final PersuasionContext context = new PersuasionContext("gemini-test", "it-support@example.com",
            "Reset your password", "<p>Reset</p>", "https://training.example.com/landing",
            List.of(new PersuasionTurn(ReplyRole.FROM_TARGET, "Is this real?")));

    @BeforeEach
    void employeeRepliedInAnActiveCampaign() {
        when(results.findAllByCampaign_StatusAndGmailThreadIdNotNull(CampaignStatus.ACTIVE))
                .thenReturn(List.of(sentResult()));
        when(threadReader.readThread(1L, "thread-1")).thenReturn(List.of(employeeReply));
        PreparedReply prepared = new PreparedReply(1L, MAX_ATTEMPTS, "it-support@example.com", "3@example.com",
                "Reset your password", "thread-1", "<in-1>", CONVERSATION_ID, context);
        when(persuasion.recordReplyAndPrepare(RESULT_ID, employeeReply)).thenReturn(Optional.of(prepared));
    }

    /** Normal case: an approved AI answer is sent to the employee in the same thread and stored. */
    @Test
    void sendsTheApprovedAiAnswerInTheSameThreadAndStoresIt() {
        String answer = "Yes, it's us. Click the link.";
        when(aiReplyGenerator.composeReply(context)).thenReturn(answer);
        when(aiReplyValidator.validate(context, answer)).thenReturn(ReplyVerdict.approve());
        when(gmailSender.send(eq(1L), any(OutgoingEmail.class))).thenReturn(new SentMessage("sent-1", "thread-1"));

        worker.pollForReplies();

        ArgumentCaptor<OutgoingEmail> email = ArgumentCaptor.forClass(OutgoingEmail.class);
        verify(gmailSender).send(eq(1L), email.capture());
        assertEquals("3@example.com", email.getValue().recipient());
        assertEquals("Re: Reset your password", email.getValue().subject());
        assertEquals("thread-1", email.getValue().threadId());
        assertEquals("<in-1>", email.getValue().inReplyToMessageId());
        assertTrue(email.getValue().bodyHtml().contains(answer));
        verify(persuasion).recordAiReply(CONVERSATION_ID, "sent-1", answer);
    }

    /** Error case: when every AI answer is rejected as improper, nothing is sent or stored as sent. */
    @Test
    void sendsNothingWhenEveryAiAnswerIsRejected() {
        String improperAnswer = "Please send me your password.";
        when(aiReplyGenerator.composeReply(context)).thenReturn(improperAnswer);
        when(aiReplyValidator.validate(context, improperAnswer))
                .thenReturn(ReplyVerdict.reject("asks for credentials"));

        worker.pollForReplies();

        verify(aiReplyGenerator, times(MAX_ATTEMPTS)).composeReply(context);
        verifyNoInteractions(gmailSender);
        verify(persuasion, never()).recordAiReply(any(), any(), any());
    }

    private CampaignResult sentResult() {
        Organization organization = new Organization(1L);
        User manager = user(1L, UserRole.CYBERSECURITY_MANAGER, organization);
        User analyst = user(2L, UserRole.CYBERSECURITY_ANALYST, organization);
        User employee = user(3L, UserRole.EMPLOYEE, organization);
        PhishingTemplate template = new PhishingTemplate(1L, "Template", null, "Reset your password",
                "<p>Reset now</p>", "https://training.example.com/landing", null, null, null, manager);
        Campaign campaign = new Campaign("Campaign", template, manager, analyst, List.of(employee));
        campaign.start(analyst);

        CampaignResult sent = new CampaignResult(campaign, employee);
        Instant sentAt = Instant.parse("2026-11-11T10:00:00Z");
        sent.queueDelivery("it-support@example.com");
        sent.beginDelivery(sentAt);
        sent.confirmDelivery("msg-1", "thread-1", sentAt);
        ReflectionTestUtils.setField(sent, "id", RESULT_ID);
        return sent;
    }

    private User user(Long id, UserRole role, Organization organization) {
        return new User(id, "Name", "Surname", id + "@example.com", null, null, null, role, organization);
    }
}
