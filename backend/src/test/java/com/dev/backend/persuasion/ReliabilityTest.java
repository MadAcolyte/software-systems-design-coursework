package com.dev.backend.persuasion;

import com.dev.backend.ai.AiReplyGenerator;
import com.dev.backend.ai.AiReplyUnavailableException;
import com.dev.backend.ai.AiReplyValidator;
import com.dev.backend.ai.ReplyRole;
import com.dev.backend.ai.ReplyVerdict;
import com.dev.backend.campaign.Campaign;
import com.dev.backend.campaign.CampaignDeliveryWorker;
import com.dev.backend.campaign.CampaignOutcome;
import com.dev.backend.campaign.CampaignResult;
import com.dev.backend.campaign.CampaignResultRepo;
import com.dev.backend.email.IncomingEmail;
import com.dev.backend.email.MessageNotSentException;
import com.dev.backend.email.OutgoingEmail;
import com.dev.backend.gmail.GmailSender;
import com.dev.backend.gmail.GmailThreadReader;
import com.dev.backend.organization.Organization;
import com.dev.backend.report.ReportScanWorker;
import com.dev.backend.template.PhishingTemplate;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Second quality attribute "Reliability" (stage I plan): when the AI or the e-mail service fails, the
 * employees' replies and the simulation state stay in the database, and the failure changes nothing
 * that was already recorded.
 *
 * <p>Setup: an active campaign with three employees who received the phishing e-mail. The database,
 * transactions and services are real; only Gemini and Gmail are replaced, and they fail on purpose.
 *
 * <p>Success criterion: 100 % of the replies received during the outage are stored, the outcome stays
 * "no reaction yet", nothing unsent is recorded as sent, and polling again does not duplicate anything.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:reliability-test;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
class ReliabilityTest {
    private static final List<String> EMPLOYEE_EMAILS =
            List.of("first@example.com", "second@example.com", "third@example.com");
    private static final String EMPLOYEE_REPLY = "Kodėl šią informaciją gavau aš?";
    private static final String AI_ANSWER = "Seminaras skirtas visiems skyriaus darbuotojams.";

    @Autowired CampaignResultRepo results;
    @Autowired ReplyConversationRepo conversations;
    @Autowired PersuasionReplyService persuasion;
    @Autowired EntityManager entities;
    @Autowired PlatformTransactionManager transactionManager;

    // The schedulers are replaced so they stay idle; the test runs one poll at a time by itself.
    @MockitoBean CampaignDeliveryWorker scheduledDeliveryWorker;
    @MockitoBean IncomingReplyWorker scheduledReplyWorker;
    @MockitoBean ReportScanWorker scheduledReportWorker;

    // The external services: Gmail (reading and sending) and Gemini (writing and reviewing answers).
    @MockitoBean GmailSender gmail;
    private final GmailThreadReader inbox = mock(GmailThreadReader.class);
    private final AiReplyGenerator ai = mock(AiReplyGenerator.class);
    private final AiReplyValidator aiReview = mock(AiReplyValidator.class);

    private TransactionTemplate transaction;
    private IncomingReplyWorker replyWorker;
    private Long campaignId;

    @BeforeEach
    void activeCampaignWhereEveryEmployeeReplied() {
        transaction = new TransactionTemplate(transactionManager);
        campaignId = transaction.execute(status -> createActiveCampaign());
        replyWorker = new IncomingReplyWorker(results, inbox, persuasion, ai, aiReview, gmail);

        when(aiReview.validate(any(), anyString())).thenReturn(ReplyVerdict.approve());
        for (CampaignResult result : campaignResults()) {
            when(inbox.readThread(anyLong(), eq(result.getGmailThreadId())))
                    .thenReturn(List.of(replyFrom(result)));
        }
    }

    @Test
    void repliesAndStateAreKeptWhenTheAiServiceIsDown() {
        when(ai.composeReply(any())).thenThrow(new AiReplyUnavailableException("Gemini unavailable"));

        replyWorker.pollForReplies();

        for (CampaignResult result : campaignResults()) {
            assertEquals(List.of(ReplyRole.FROM_TARGET), storedTurns(result),
                    "The employee's reply is stored and no AI answer is recorded");
            assertNotNull(result.getRepliedAt(), "The reply is recorded on the simulation result");
            assertEquals(CampaignOutcome.UNDETERMINED, result.getOutcome(), "The outcome is not changed");
        }
        verify(ai, times(EMPLOYEE_EMAILS.size())).composeReply(any());
        verify(gmail, never()).send(anyLong(), any(OutgoingEmail.class));
    }

    @Test
    void anAnswerGmailRejectedIsNotRecordedAsSent() {
        when(ai.composeReply(any())).thenReturn(AI_ANSWER);
        when(gmail.send(anyLong(), any(OutgoingEmail.class))).thenThrow(new MessageNotSentException("Gmail unavailable"));

        replyWorker.pollForReplies();

        verify(gmail, times(EMPLOYEE_EMAILS.size())).send(anyLong(), any(OutgoingEmail.class));
        for (CampaignResult result : campaignResults()) {
            assertEquals(List.of(ReplyRole.FROM_TARGET), storedTurns(result),
                    "Only the employee's reply is stored; the unsent AI answer is not");
        }
    }

    @Test
    void pollingAgainAfterTheOutageDoesNotDuplicateReplies() {
        when(ai.composeReply(any())).thenThrow(new AiReplyUnavailableException("Gemini unavailable"));

        replyWorker.pollForReplies();
        replyWorker.pollForReplies();

        verify(ai, times(EMPLOYEE_EMAILS.size())).composeReply(any());
        for (CampaignResult result : campaignResults()) {
            assertEquals(List.of(ReplyRole.FROM_TARGET), storedTurns(result),
                    "The same e-mail read twice is stored once");
        }
    }

    private List<CampaignResult> campaignResults() {
        return results.findAllByCampaign_Id(campaignId);
    }

    /** Reads the stored conversation in its own transaction, as a later request would. */
    private List<ReplyRole> storedTurns(CampaignResult result) {
        return transaction.execute(status -> {
            List<ReplyRole> roles = new ArrayList<>();
            conversations.findByResult_Id(result.getId()).ifPresent(conversation ->
                    conversation.getTurns().forEach(turn -> roles.add(turn.getRole())));
            return roles;
        });
    }

    private static IncomingEmail replyFrom(CampaignResult result) {
        String messageId = "<reply-" + result.getRecipientEmail() + ">";
        return new IncomingEmail(result.getGmailThreadId(), messageId, result.getRecipientEmail(), EMPLOYEE_REPLY);
    }

    /** Clears earlier data, then saves an active campaign whose phishing e-mail reached every employee. */
    private Long createActiveCampaign() {
        for (String entity : List.of("ConversationTurn", "ReplyConversation", "CampaignResult", "Campaign",
                "PhishingTemplate", "User", "Organization")) {
            entities.createQuery("delete from " + entity).executeUpdate();
        }

        Organization organization = persist(new Organization(1L));
        User manager = persist(user(1L, UserRole.CYBERSECURITY_MANAGER, organization, "manager@example.com"));
        User analyst = persist(user(2L, UserRole.CYBERSECURITY_ANALYST, organization, "analyst@example.com"));
        List<User> employees = new ArrayList<>();
        long id = 10L;
        for (String email : EMPLOYEE_EMAILS) {
            employees.add(persist(user(id++, UserRole.EMPLOYEE, organization, email)));
        }
        PhishingTemplate template = persist(new PhishingTemplate(1L, "Vidinio seminaro informacija", null,
                "Seminaras", "<p>Registracija: {{link}}</p>", null, null, null, null, manager));
        Campaign campaign = persist(new Campaign("K1", template, manager, analyst, employees));
        campaign.start(analyst);

        Instant sentAt = Instant.now().minusSeconds(60);
        for (User employee : employees) {
            CampaignResult result = new CampaignResult(campaign, employee);
            String token = "token-" + employee.getId();
            // A tracking link is required: without it the AI is never asked to answer.
            result.queueDelivery("sender@example.com", token, "http://localhost:8080/landing/" + token);
            result.beginDelivery(sentAt);
            result.confirmDelivery("message-" + employee.getId(), "thread-" + employee.getId(), sentAt);
            persist(result);
        }
        return campaign.getId();
    }

    private <T> T persist(T entity) {
        entities.persist(entity);
        return entity;
    }

    private static User user(Long id, UserRole role, Organization organization, String email) {
        return new User(id, "Name", "Surname", email, "hash", null, Instant.now(), role, organization);
    }
}
