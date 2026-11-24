package com.dev.backend.campaign;

import com.dev.backend.email.DeliveryOutcomeUnknownException;
import com.dev.backend.email.MessageNotSentException;
import com.dev.backend.email.OutgoingEmail;
import com.dev.backend.email.SentMessage;
import com.dev.backend.error.ConflictException;
import com.dev.backend.error.InvalidInputException;
import com.dev.backend.gmail.GmailConnection;
import com.dev.backend.gmail.GmailConnectionPurpose;
import com.dev.backend.gmail.GmailSender;
import com.dev.backend.organization.Organization;
import com.dev.backend.repository.CampaignRepo;
import com.dev.backend.repository.CampaignResultRepo;
import com.dev.backend.repository.GmailConnectionRepo;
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
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:delivery-test;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
class CampaignDeliveryIntegrationTest {
    @Autowired CampaignDeliveryService deliveries;
    @Autowired CampaignRepo campaigns;
    @Autowired CampaignResultRepo results;
    @Autowired GmailConnectionRepo connections;
    @Autowired EntityManager entities;
    @Autowired PlatformTransactionManager transactionManager;
    @MockitoBean GmailSender gmail;
    // Keep the scheduler idle; tests explicitly run one worker tick at a time.
    @MockitoBean CampaignDeliveryWorker scheduledWorker;
    private TransactionTemplate transaction;
    private CampaignDeliveryWorker worker;
    private Long campaignId;
    private User analyst;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);
        worker = new CampaignDeliveryWorker(deliveries, gmail);
        transaction.executeWithoutResult(status -> {
            results.deleteAll();
            campaigns.deleteAll();
            connections.deleteAll();
            entities.flush();
            entities.createQuery("delete from PhishingTemplate").executeUpdate();
            entities.createQuery("delete from User").executeUpdate();
            entities.createQuery("delete from Organization").executeUpdate();
            entities.clear();
            Organization organization = new Organization(1L);
            entities.persist(organization);
            User manager = user(1L, UserRole.CYBERSECURITY_MANAGER, organization, "manager@example.com");
            analyst = user(2L, UserRole.CYBERSECURITY_ANALYST, organization, "analyst@example.com");
            User first = user(3L, UserRole.EMPLOYEE, organization, "first@example.com");
            User second = user(4L, UserRole.EMPLOYEE, organization, "second@example.com");
            for (User user : List.of(manager, analyst, first, second)) entities.persist(user);
            PhishingTemplate template = new PhishingTemplate(1L, "Template", null, "Subject", "<p>Body</p>",
                    null, null, null, null, manager);
            entities.persist(template);
            Campaign campaign = new Campaign("Training", template, manager, analyst, List.of(first, second));
            campaign.start(analyst);
            entities.persist(campaign);
            entities.persist(new GmailConnection(organization, GmailConnectionPurpose.SENDER, "encrypted", "scope"));
            entities.flush();
            campaignId = campaign.getId();
        });
        when(gmail.send(anyLong(), any(OutgoingEmail.class))).thenAnswer(call -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive(),
                    "Sending must not hold a database transaction");
            String recipient = call.<OutgoingEmail>getArgument(1).recipient();
            return new SentMessage("gmail-" + recipient, "thread-" + recipient);
        });
    }

    @Test
    void persistsOneJobPerTargetAndSendsOnceAcrossRepeatedRequests() {
        queueDeliveries();
        queueDeliveries();
        assertEquals(2, results.count());
        worker.sendNext();
        worker.sendNext();
        queueDeliveries();
        worker.sendNext();
        assertEquals(2, results.count());
        for (CampaignResult result : jobs()) {
            assertEquals(DeliveryStatus.SENT, result.getDeliveryStatus());
            assertNotNull(result.getGmailMessageId());
            assertNotNull(result.getSentAt());
            assertEquals(ParticipantState.SENT, result.getState());
        }
        verify(gmail).send(1L, email("first@example.com"));
        verify(gmail).send(1L, email("second@example.com"));
        verifyNoMoreInteractions(gmail);
    }

    @Test
    void concurrentSendRequestsDoNotCreateDuplicateJobs() throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var calls = List.of(executor.submit(() -> concurrentEnqueue(ready, start)),
                    executor.submit(() -> concurrentEnqueue(ready, start)));
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            for (var call : calls) call.get(10, TimeUnit.SECONDS);
        }
        assertEquals(2, results.count());
    }

    @Test
    void pauseStopsNewReservationsAndResumeContinuesExistingQueue() {
        queueDeliveries();
        transaction.executeWithoutResult(status -> campaigns.findById(campaignId).orElseThrow().pause(analyst));
        worker.sendNext();
        verifyNoInteractions(gmail);
        transaction.executeWithoutResult(status -> campaigns.findById(campaignId).orElseThrow().start(analyst));
        worker.sendNext();
        assertEquals(1, jobs().stream().filter(job -> job.getDeliveryStatus() == DeliveryStatus.SENT).count());
    }

    @Test
    void savesConfirmationEvenWhenCampaignCompletesDuringSending() {
        queueDeliveries();
        CampaignResult job = deliveries.claimNext().orElseThrow();
        transaction.executeWithoutResult(status -> campaigns.findById(campaignId).orElseThrow().complete(analyst));
        deliveries.confirm(job.getId(), "gmail-confirmed", "thread-confirmed");
        CampaignResult saved = results.findById(job.getId()).orElseThrow();
        assertEquals(DeliveryStatus.SENT, saved.getDeliveryStatus());
        assertNotNull(saved.getSentAt());
        assertEquals("gmail-confirmed", saved.getGmailMessageId());
        assertTrue(deliveries.claimNext().isEmpty());
    }

    @Test
    void queuedContentSurvivesLaterChangesToTemplateAndRecipient() {
        queueDeliveries();
        transaction.executeWithoutResult(status -> {
            entities.find(PhishingTemplate.class, 1L).setSubject("Changed");
            entities.find(PhishingTemplate.class, 1L).setBodyHtml("Changed");
            entities.find(User.class, 3L).setEmail("changed@example.com");
        });
        worker.sendNext();
        worker.sendNext();
        verify(gmail).send(1L, email("first@example.com"));
    }

    @Test
    void unknownAndFailedAttemptsAreNotRetriedByWorkerOrSendEndpoint() {
        queueDeliveries();
        when(gmail.send(anyLong(), emailTo("first@example.com")))
                .thenThrow(new DeliveryOutcomeUnknownException("Gmail did not answer"));
        when(gmail.send(anyLong(), emailTo("second@example.com")))
                .thenThrow(new MessageNotSentException("Invalid message"));
        worker.sendNext();
        worker.sendNext();
        queueDeliveries();
        worker.sendNext();
        List<DeliveryStatus> states = jobs().stream().map(CampaignResult::getDeliveryStatus).toList();
        assertTrue(states.contains(DeliveryStatus.UNKNOWN));
        assertTrue(states.contains(DeliveryStatus.FAILED));
        verify(gmail, times(2)).send(anyLong(), any(OutgoingEmail.class));
    }

    @Test
    void staleProcessingAttemptBecomesUnknownInsteadOfBeingResent() {
        queueDeliveries();
        Long staleId = transaction.execute(status -> {
            CampaignResult job = results.findAllByCampaign_Id(campaignId).getFirst();
            job.beginDelivery(Instant.now().minusSeconds(600));
            return job.getId();
        });
        CampaignResult next = deliveries.claimNext().orElseThrow();
        assertNotEquals(staleId, next.getId());
        assertEquals(DeliveryStatus.UNKNOWN, results.findById(staleId).orElseThrow().getDeliveryStatus());
        assertTrue(deliveries.claimNext().isEmpty());
        // A late known confirmation still replaces the uncertain outcome.
        deliveries.confirm(staleId, "late-confirmation", "thread-late");
        assertEquals(DeliveryStatus.SENT, results.findById(staleId).orElseThrow().getDeliveryStatus());
    }

    @Test
    void missingConnectionAndInvalidSenderLeaveQueueEmpty() {
        assertThrows(InvalidInputException.class, () -> deliveries.queueDeliveries(campaignId, analyst,
                "sender@example.com\r\nBcc: other@example.com"));
        connections.deleteAll();
        assertThrows(ConflictException.class, this::queueDeliveries);
        assertEquals(0, results.count());
    }

    @Test
    void concurrentWorkersReserveDifferentJobs() throws Exception {
        queueDeliveries();
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(deliveries::claimNext);
            var second = executor.submit(deliveries::claimNext);
            Long firstId = first.get(10, TimeUnit.SECONDS).orElseThrow().getId();
            Long secondId = second.get(10, TimeUnit.SECONDS).orElseThrow().getId();
            assertNotEquals(firstId, secondId);
        }
        assertTrue(deliveries.claimNext().isEmpty());
    }

    @Test
    void reusesExistingResultsAndSkipsParticipantsAlreadySentBeforeQueuing() {
        Long sentResultId = transaction.execute(status -> {
            Campaign campaign = campaigns.findById(campaignId).orElseThrow();
            CampaignResult sent = new CampaignResult(campaign, campaign.getTargets().getFirst());
            // Simulates a row sent before queued delivery existed: sentAt is set but deliveryStatus is not.
            ReflectionTestUtils.setField(sent, "sentAt", Instant.now());
            results.save(sent);
            results.save(new CampaignResult(campaign, campaign.getTargets().getLast()));
            return sent.getId();
        });

        queueDeliveries();
        assertEquals(2, results.count());
        worker.sendNext();
        worker.sendNext();

        CampaignResult previouslySent = results.findById(sentResultId).orElseThrow();
        assertNull(previouslySent.getDeliveryStatus());
        assertNotNull(previouslySent.getSentAt());
        verify(gmail).send(1L, email("second@example.com"));
        verifyNoMoreInteractions(gmail);
    }

    @Test
    void confirmationPersistenceFailureDoesNotReclassifyOrRepeatTheSend() {
        queueDeliveries();
        CampaignResult job = deliveries.claimNext().orElseThrow();
        CampaignDeliveryService deliveryService = mock(CampaignDeliveryService.class);
        when(deliveryService.claimNext()).thenReturn(java.util.Optional.of(job));
        RuntimeException databaseFailure = new IllegalStateException("Confirmation could not be saved");
        doThrow(databaseFailure).when(deliveryService).confirm(eq(job.getId()), anyString(), anyString());

        CampaignDeliveryWorker worker = new CampaignDeliveryWorker(deliveryService, gmail);
        assertSame(databaseFailure, assertThrows(RuntimeException.class, worker::sendNext));

        verify(deliveryService, never()).fail(anyLong(), any());
        verify(gmail, times(1)).send(anyLong(), any(OutgoingEmail.class));
        assertEquals(DeliveryStatus.PROCESSING, results.findById(job.getId()).orElseThrow().getDeliveryStatus());
    }

    @Test
    void deliveryProgressShowsQueuedSnapshotsAcrossCampaignStates() {
        transaction.executeWithoutResult(status -> {
            Campaign campaign = campaigns.findById(campaignId).orElseThrow();
            results.save(new CampaignResult(campaign, campaign.getTargets().getFirst()));
        });
        assertTrue(deliveries.getDeliveries(campaignId, analyst).isEmpty());
        queueDeliveries();
        List<CampaignDeliveryRecord> pending = deliveries.getDeliveries(campaignId, analyst);
        assertEquals(2, pending.size());
        assertTrue(pending.stream().allMatch(record -> record.status() == DeliveryStatus.PENDING && record.sentAt() == null));
        transaction.executeWithoutResult(status -> entities.find(User.class, 3L).setEmail("changed@example.com"));
        worker.sendNext();
        List<CampaignDeliveryRecord> progress = deliveries.getDeliveries(campaignId, analyst);
        CampaignDeliveryRecord sent = progress.stream()
                .filter(record -> record.status() == DeliveryStatus.SENT).findFirst().orElseThrow();
        assertNotNull(sent.sentAt());
        assertTrue(progress.stream().anyMatch(record -> record.recipient().equals("first@example.com")));
        assertTrue(progress.stream().anyMatch(record -> record.status() == DeliveryStatus.PENDING));
        transaction.executeWithoutResult(status -> campaigns.findById(campaignId).orElseThrow().pause(analyst));
        assertEquals(2, deliveries.getDeliveries(campaignId, analyst).size());
        transaction.executeWithoutResult(status -> campaigns.findById(campaignId).orElseThrow().complete(analyst));
        assertEquals(2, deliveries.getDeliveries(campaignId, analyst).size());
        assertEquals(2, results.count());
    }

    private void queueDeliveries() {
        deliveries.queueDeliveries(campaignId, analyst, "sender@example.com");
    }

    private static OutgoingEmail email(String recipient) {
        return new OutgoingEmail("sender@example.com", recipient, "Subject", "<p>Body</p>");
    }

    private static OutgoingEmail emailTo(String recipient) {
        return argThat(email -> email != null && recipient.equals(email.recipient()));
    }

    private List<CampaignResult> jobs() {
        return results.findAllByCampaign_Id(campaignId);
    }

    private void concurrentEnqueue(CountDownLatch ready, CountDownLatch start) {
        ready.countDown();
        try {
            if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Start timed out");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
        queueDeliveries();
    }

    private User user(Long id, UserRole role, Organization organization, String email) {
        return new User(id, "Name", "Surname", email, null, null, null, role, organization);
    }
}
