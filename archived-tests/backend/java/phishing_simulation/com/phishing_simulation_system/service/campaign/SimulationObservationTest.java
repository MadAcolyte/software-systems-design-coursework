package phishing_simulation.com.phishing_simulation_system.service.campaign;

import phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext;
import phishing_simulation.com.phishing_simulation_system.service.exception.ResourceNotFoundException;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import phishing_simulation.com.phishing_simulation_system.domain.repository.OrganizationRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.*;
import phishing_simulation.com.phishing_simulation_system.support.TwoOrganizationFixture;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class SimulationObservationTest {
    private TwoOrganizationFixture db;
    private JpaUnitOfWork work;
    private OrganizationRepository repository;
    private long org, campaignId, resultId, foreignCampaign, foreignResult, otherResult;
    private ActorContext analyst;
    private Instant start, end;

    @BeforeEach void setup() {
        db = new TwoOrganizationFixture();
        work = new JpaUnitOfWork(db.factory);
        repository = new JpaOrganizationRepository(work);
        org = work.read(em -> em.createQuery("select o.id from Organization o where o.code = 'a'", Long.class).getSingleResult());
        analyst = repository.read(org, s -> ActorContext.from(s.findByOrganizationAndEmail("analyst@a.example.invalid").orElseThrow()));
        Campaign campaign = repository.read(org, s -> s.findForAnalyst(analyst.userId()).getFirst());
        campaignId = campaign.getId(); resultId = campaign.getTargets().getFirst().getId();
        otherResult = campaign.getTargets().get(1).getId();
        start = campaign.getSchedule().getStartsAt(); end = campaign.getSchedule().getEndsAt();
        work.read(em -> {
            Campaign foreign = em.createQuery("select c from Campaign c where c.organization.code = 'b'", Campaign.class).getSingleResult();
            foreignCampaign = foreign.getId(); foreignResult = foreign.getTargets().getFirst().getId(); return null;
        });
        lifecycle(start).start(campaignId);
        repository.inTransaction(org, s -> { s.lockResult(campaignId, resultId).markSent(start); return null; });
    }
    @AfterEach void close() { db.close(); }
    private AnalystSimulationService lifecycle(Instant now) {
        return new AnalystSimulationService(repository, analyst, Clock.fixed(now, ZoneOffset.UTC));
    }
    private SimulationObservationService service(Instant now) {
        return new SimulationObservationService(repository, Clock.fixed(now, ZoneOffset.UTC));
    }
    private OrganizationRepository.EventView record(SimulationEventType type, Instant now, String key) {
        return service(now).record(org, campaignId, resultId, type, "test-mailbox", key);
    }
    private List<OrganizationRepository.EventView> events() { return repository.read(org, s -> s.events(campaignId, resultId)); }
    private OrganizationRepository.ResultView result() { return repository.read(org, s -> s.result(campaignId, resultId).orElseThrow()); }

    @ParameterizedTest @EnumSource(value = SimulationEventType.class, names = {"CLICKED", "REPORTED"})
    void bothOrdersPersistAtEqualRegistrationTime(SimulationEventType first) {
        var second = first == SimulationEventType.CLICKED ? SimulationEventType.REPORTED : SimulationEventType.CLICKED;
        assertEquals(EventReason.FIRST_ACTION, record(first, start, "one").reason());
        assertEquals(EventReason.TERMINAL_OUTCOME, record(second, start, "two").reason());
        assertEquals(first == SimulationEventType.CLICKED ? SimulationOutcome.FAILED : SimulationOutcome.SUCCESSFUL_DETECTION, result().outcome());
        assertEquals(List.of(1L, 2L), events().stream().map(OrganizationRepository.EventView::sequence).toList());
        assertEquals(List.of(first, second), events().stream().map(OrganizationRepository.EventView::type).toList());
        assertTrue(events().stream().allMatch(e -> e.registeredAt().equals(start)));
    }

    @Test void observationsPausedActionsAndDuplicatesRemainEvidence() {
        record(SimulationEventType.OPENED, start, "open");
        record(SimulationEventType.REPLIED, start, "reply");
        assertEquals(SimulationOutcome.UNDETERMINED, result().outcome());
        lifecycle(start).pause(campaignId);
        record(SimulationEventType.REPORTED, start, "report");
        assertEquals(EventReason.DUPLICATE, record(SimulationEventType.REPORTED, start.plusSeconds(1), "report").reason());
        record(SimulationEventType.CLICKED, start.plusSeconds(2), "click");
        assertEquals(SimulationOutcome.SUCCESSFUL_DETECTION, result().outcome());
        assertEquals(5, events().size());
        assertEquals(List.of(1L, 2L, 3L, 4L, 5L), events().stream().map(OrganizationRepository.EventView::sequence).toList());
    }

    @Test void duplicateReplyAlsoEnforcesExpiryAndKeysAreScopedBySourceAndType() {
        record(SimulationEventType.REPLIED, start, "same");
        assertEquals(EventReason.DUPLICATE, record(SimulationEventType.REPLIED, end, "same").reason());
        assertEquals(SimulationOutcome.NO_RESPONSE, result().outcome());
        assertEquals(EventDisposition.LATE, record(SimulationEventType.CLICKED, end.plusSeconds(1), "same").disposition());
        assertEquals(EventDisposition.LATE, service(end).record(org, campaignId, resultId, SimulationEventType.REPLIED, "other-mailbox", "same").disposition());
        assertEquals(4, events().size());
    }

    @Test void expiryAndUnsentCancellationDoNotNeedScheduler() {
        assertEquals(EventDisposition.LATE, record(SimulationEventType.CLICKED, end, "late").disposition());
        assertEquals(SimulationOutcome.NO_RESPONSE, result().outcome());
        assertEquals(end, result().completedAt());
        var unsent = service(start).record(org, campaignId, otherResult, SimulationEventType.REPORTED, null, null);
        assertEquals(EventReason.DELIVERY_NOT_CONFIRMED, unsent.reason());
        service(end).record(org, campaignId, otherResult, SimulationEventType.CLICKED, null, null);
        var cancelled = repository.read(org, s -> s.result(campaignId, otherResult).orElseThrow());
        assertEquals(SimulationState.CANCELLED, cancelled.state());
        assertEquals(SimulationOutcome.UNDETERMINED, cancelled.outcome());
    }

    @Test void lifecycleEarlyCompletionPreservesWinnerAndCancelsSentAndUnsent() {
        record(SimulationEventType.REPORTED, start, "report");
        repository.inTransaction(org, s -> { s.lockResult(campaignId, otherResult).markSent(start); return null; });
        lifecycle(start.plusSeconds(1)).complete(campaignId);
        assertEquals(SimulationOutcome.SUCCESSFUL_DETECTION, result().outcome());
        var results = repository.read(org, s -> s.results(campaignId));
        assertEquals(2, results.stream().filter(r -> r.state() == SimulationState.CANCELLED).count());
        assertTrue(results.stream().noneMatch(r -> r.outcome() == SimulationOutcome.NO_RESPONSE));
        assertEquals(EventReason.CANCELLED, service(start.plusSeconds(2)).record(org, campaignId, otherResult,
                SimulationEventType.CLICKED, null, null).reason());
    }

    @Test void foreignAndMismatchedParentsHaveNoPartialWrites() {
        assertThrows(ResourceNotFoundException.class, () -> service(start).record(org, foreignCampaign, foreignResult, SimulationEventType.CLICKED, null, null));
        assertThrows(ResourceNotFoundException.class, () -> service(start).record(org, campaignId, foreignResult, SimulationEventType.REPORTED, null, null));
        assertTrue(repository.read(org, s -> s.events(foreignCampaign, foreignResult)).isEmpty());
        assertEquals(0, db.count("SimulationEvent"));
        assertEquals(SimulationOutcome.UNDETERMINED, result().outcome());
    }

    @Test void exceptionAfterFlushedEventRollsBackEventOutcomeAndSequence() {
        assertThrows(IllegalStateException.class, () -> work.inTransaction(em -> {
            record(SimulationEventType.CLICKED, start, "rollback");
            em.flush();
            throw new IllegalStateException("injected failure after event insert and result update");
        }));
        assertTrue(events().isEmpty());
        assertEquals(SimulationOutcome.UNDETERMINED, result().outcome());
        assertEquals(1L, record(SimulationEventType.REPORTED, start, "rollback").sequence());
        assertEquals(SimulationOutcome.SUCCESSFUL_DETECTION, result().outcome());
    }

    @Test void databaseAppendFailureRollsBackOutcomeAndSequence() {
        record(SimulationEventType.OPENED, start, "original");
        assertThrows(RuntimeException.class, () -> work.inTransaction(em -> {
            repository.inTransaction(org, s -> {
                var r = s.lockResult(campaignId, resultId);
                r.recordClicked(start);
                // Force the database unique constraint to reject the append after the outcome changed.
                em.persist(new SimulationEvent(r, 1, start, SimulationEventType.CLICKED,
                        EventDisposition.ACCEPTED, EventReason.FIRST_ACTION, null, null));
                em.flush(); return null;
            });
            return null;
        }));
        assertEquals(SimulationOutcome.UNDETERMINED, result().outcome());
        assertEquals(1, events().size());
        assertEquals(2L, record(SimulationEventType.REPORTED, start, "retry").sequence());
    }

    @Test void eventOwnershipConstraintRejectsForeignSimulationAndDeletionIsBlocked() {
        var event = record(SimulationEventType.OPENED, start, "original");
        assertThrows(RuntimeException.class, () -> work.inTransaction(em -> {
            em.createNativeQuery("insert into SimulationEvent (simulation_id, organization_id, sequenceNumber, registeredAt, type, disposition, reason) " +
                    "values (:result, :org, 1, :time, 'OPENED', 'ACCEPTED', 'OBSERVATION')")
                    .setParameter("result", foreignResult).setParameter("org", org).setParameter("time", start).executeUpdate();
            return null;
        }));
        assertThrows(IllegalStateException.class, () -> work.inTransaction(em -> {
            em.remove(em.find(SimulationEvent.class, event.id())); return null;
        }));
        assertEquals(1, events().size());
        assertThrows(IllegalStateException.class, () -> repository.read(org, s -> s.appendEvent(
                null, start, SimulationEventType.OPENED, EventDisposition.ACCEPTED, EventReason.OBSERVATION, null, null)));
    }

    @Test void concurrentClickReportCommitsOneWinnerAndDistinctSequences() throws Exception {
        try (var executor = Executors.newFixedThreadPool(2)) {
            var ready = new CountDownLatch(2);
            var go = new CountDownLatch(1);
            List<Future<OrganizationRepository.EventView>> futures = new ArrayList<>();
            for (var type : List.of(SimulationEventType.CLICKED, SimulationEventType.REPORTED)) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    assertTrue(go.await(10, TimeUnit.SECONDS));
                    return record(type, start, type.name());
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS)); go.countDown();
            for (var f : futures) f.get(20, TimeUnit.SECONDS);
        }
        var history = events();
        assertEquals(List.of(1L, 2L), history.stream().map(OrganizationRepository.EventView::sequence).toList());
        assertEquals(EventReason.FIRST_ACTION, history.getFirst().reason());
        assertEquals(EventReason.TERMINAL_OUTCOME, history.getLast().reason());
        assertEquals(history.getFirst().type() == SimulationEventType.CLICKED ? SimulationOutcome.FAILED : SimulationOutcome.SUCCESSFUL_DETECTION, result().outcome());
    }
}
