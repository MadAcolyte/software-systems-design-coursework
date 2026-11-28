package com.dev.backend.persuasion;

import com.dev.backend.ai.AiReplyGenerator;
import com.dev.backend.ai.AiReplyUnavailableException;
import com.dev.backend.ai.AiReplyValidator;
import com.dev.backend.ai.ReplyRole;
import com.dev.backend.ai.ReplyVerdict;
import com.dev.backend.campaign.Campaign;
import com.dev.backend.campaign.CampaignDeliveryService;
import com.dev.backend.campaign.CampaignDeliveryWorker;
import com.dev.backend.campaign.CampaignOutcome;
import com.dev.backend.campaign.CampaignResult;
import com.dev.backend.campaign.CampaignResultRepo;
import com.dev.backend.campaign.ParticipantState;
import com.dev.backend.email.IncomingEmail;
import com.dev.backend.email.MessageNotSentException;
import com.dev.backend.email.OutgoingEmail;
import com.dev.backend.email.SentMessage;
import com.dev.backend.gmail.GmailConnection;
import com.dev.backend.gmail.GmailConnectionPurpose;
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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Second quality attribute "Patikimumas" (stage I plan): an employee's reply and the simulation state
 * must survive when the AI or e-mail service fails, and the failure must not change data already recorded.
 *
 * <p>Real database and services; only the external providers (Gemini, Gmail) are replaced, and they fail
 * on purpose. Success criterion: 100 % of employee replies received during the outage are stored, and
 * no outcome, state or earlier conversation turn changes.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:reliability-test;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
class ReliabilityTest {
    private static final String SENDER = "sender@example.com";
    private static final List<String> EMPLOYEES = List.of("first@example.com", "second@example.com",
            "third@example.com");

    @Autowired CampaignDeliveryService deliveries;
    @Autowired CampaignResultRepo results;
    @Autowired ReplyConversationRepo conversations;
    @Autowired PersuasionReplyService persuasion;
    @Autowired EntityManager entities;
    @Autowired PlatformTransactionManager transactionManager;

    @MockitoBean GmailSender gmail;
    // Keep every scheduler idle; the test runs one poll at a time.
    @MockitoBean CampaignDeliveryWorker scheduledDeliveryWorker;
    @MockitoBean IncomingReplyWorker scheduledReplyWorker;
    @MockitoBean ReportScanWorker scheduledReportWorker;

    private final GmailThreadReader threadReader = mock(GmailThreadReader.class);
    private final AiReplyGenerator ai = mock(AiReplyGenerator.class);
    private final AiReplyValidator validator = mock(AiReplyValidator.class);
    private TransactionTemplate transaction;
    private IncomingReplyWorker replyWorker;
    private Long campaignId;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);
        transaction.executeWithoutResult(status -> createActiveCampaignWithDeliveredEmails());
        when(validator.validate(any(), anyString())).thenReturn(ReplyVerdict.approve());
        replyWorker = new IncomingReplyWorker(results, threadReader, persuasion, ai, validator, gmail);
    }

    @Test
    void everyReplyIsStoredWhileTheAiServiceIsDown() {
        when(ai.composeReply(any())).thenThrow(new AiReplyUnavailableException("Gemini unavailable"));
        givenEveryEmployeeReplied("Kodėl šią informaciją gavau aš?");

        replyWorker.pollForReplies();

        for (CampaignResult result : results()) {
            assertEquals(List.of(ReplyRole.FROM_TARGET), turnRoles(result.getId()),
                    "The reply is stored and no AI answer is recorded");
            assertNotNull(result.getRepliedAt());
            assertEquals(CampaignOutcome.UNDETERMINED, result.getOutcome());
            assertEquals(ParticipantState.SENT, result.getState());
        }
        verify(gmail, never()).send(anyLong(), argThat(email -> email.threadId() != null));
    }

    @Test
    void anAiFailureDoesNotChangeTheEarlierConversation() {
        when(ai.composeReply(any())).thenReturn("Seminaras skirtas visiems skyriaus darbuotojams.");
        givenEveryEmployeeReplied("Kodėl šią informaciją gavau aš?");
        replyWorker.pollForReplies();

        when(ai.composeReply(any())).thenThrow(new AiReplyUnavailableException("Gemini unavailable"));
        givenEveryEmployeeRepliedAgain("O kas organizuoja?");
        replyWorker.pollForReplies();

        for (CampaignResult result : results()) {
            assertEquals(List.of(ReplyRole.FROM_TARGET, ReplyRole.FROM_AI, ReplyRole.FROM_TARGET),
                    turnRoles(result.getId()));
            assertEquals(CampaignOutcome.UNDETERMINED, result.getOutcome());
        }
    }

    @Test
    void aReplyIsStoredWhenGmailRejectsTheAiAnswer() {
        when(ai.composeReply(any())).thenReturn("Seminaras skirtas visiems skyriaus darbuotojams.");
        when(gmail.send(anyLong(), argThat(email -> email != null && email.threadId() != null)))
                .thenThrow(new MessageNotSentException("Gmail unavailable"));
        givenEveryEmployeeReplied("Kodėl šią informaciją gavau aš?");

        replyWorker.pollForReplies();

        for (CampaignResult result : results()) {
            assertEquals(List.of(ReplyRole.FROM_TARGET), turnRoles(result.getId()),
                    "An answer that was not delivered is not recorded as sent");
        }
    }

    @Test
    void pollingAgainAfterTheOutageDoesNotDuplicateStoredReplies() {
        when(ai.composeReply(any())).thenThrow(new AiReplyUnavailableException("Gemini unavailable"));
        givenEveryEmployeeReplied("Kodėl šią informaciją gavau aš?");

        replyWorker.pollForReplies();
        replyWorker.pollForReplies();

        for (CampaignResult result : results()) {
            assertEquals(1, turnRoles(result.getId()).size());
        }
    }

    private void givenEveryEmployeeReplied(String text) {
        for (CampaignResult result : results()) {
            when(threadReader.readThread(anyLong(), eq(result.getGmailThreadId())))
                    .thenReturn(List.of(reply(result, "reply-1", text)));
        }
    }

    private void givenEveryEmployeeRepliedAgain(String text) {
        for (CampaignResult result : results()) {
            when(threadReader.readThread(anyLong(), eq(result.getGmailThreadId()))).thenReturn(List.of(
                    reply(result, "reply-1", "Kodėl šią informaciją gavau aš?"),
                    reply(result, "reply-2", text)));
        }
    }

    private static IncomingEmail reply(CampaignResult result, String messageId, String text) {
        return new IncomingEmail(result.getGmailThreadId(), messageId + "-" + result.getRecipientEmail(),
                result.getRecipientEmail(), text);
    }

    private List<CampaignResult> results() {
        return results.findAllByCampaign_Id(campaignId);
    }

    private List<ReplyRole> turnRoles(Long resultId) {
        return transaction.execute(status -> {
            List<ReplyRole> roles = new ArrayList<>();
            conversations.findByResult_Id(resultId)
                    .ifPresent(conversation -> conversation.getTurns().forEach(turn -> roles.add(turn.getRole())));
            return roles;
        });
    }

    private void createActiveCampaignWithDeliveredEmails() {
        entities.createQuery("delete from ConversationTurn").executeUpdate();
        entities.createQuery("delete from ReplyConversation").executeUpdate();
        entities.createQuery("delete from CampaignResult").executeUpdate();
        entities.createQuery("delete from Campaign").executeUpdate();
        entities.createQuery("delete from GmailConnection").executeUpdate();
        entities.createQuery("delete from PhishingTemplate").executeUpdate();
        entities.createQuery("delete from User").executeUpdate();
        entities.createQuery("delete from Organization").executeUpdate();

        Organization organization = new Organization(1L);
        entities.persist(organization);
        User manager = user(1L, UserRole.CYBERSECURITY_MANAGER, organization, "manager@example.com");
        User analyst = user(2L, UserRole.CYBERSECURITY_ANALYST, organization, "analyst@example.com");
        entities.persist(manager);
        entities.persist(analyst);
        List<User> targets = new ArrayList<>();
        long id = 10L;
        for (String email : EMPLOYEES) {
            User target = user(id++, UserRole.EMPLOYEE, organization, email);
            entities.persist(target);
            targets.add(target);
        }
        PhishingTemplate template = new PhishingTemplate(1L, "Vidinio seminaro informacija", null, "Seminaras",
                "<p>Registracija: {{link}}</p>", null, null, null, null, manager);
        entities.persist(template);
        Campaign campaign = new Campaign("K1", template, manager, analyst, targets);
        campaign.start(analyst);
        entities.persist(campaign);
        entities.persist(new GmailConnection(organization, GmailConnectionPurpose.SENDER, "encrypted", "scope"));
        entities.flush();
        campaignId = campaign.getId();

        deliverPhishingEmails(analyst);
    }

    private void deliverPhishingEmails(User analyst) {
        when(gmail.send(anyLong(), any(OutgoingEmail.class))).thenAnswer(call -> {
            String recipient = call.<OutgoingEmail>getArgument(1).recipient();
            return new SentMessage("gmail-" + recipient, "thread-" + recipient);
        });
        deliveries.queueDeliveries(campaignId, analyst, SENDER);
        CampaignDeliveryWorker deliveryWorker = new CampaignDeliveryWorker(deliveries, gmail);
        for (int i = 0; i < EMPLOYEES.size(); i++) {
            deliveryWorker.sendNext();
        }
    }

    private static User user(Long id, UserRole role, Organization organization, String email) {
        return new User(id, "Name", "Surname", email, "hash", null, Instant.now(), role, organization);
    }
}
