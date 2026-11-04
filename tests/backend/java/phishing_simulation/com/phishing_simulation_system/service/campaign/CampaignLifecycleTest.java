package phishing_simulation.com.phishing_simulation_system.service.campaign;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import phishing_simulation.com.phishing_simulation_system.domain.repository.OrganizationRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaOrganizationRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork;
import phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext;
import phishing_simulation.com.phishing_simulation_system.support.TwoOrganizationFixture;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@org.junit.jupiter.api.extension.ExtendWith(phishing_simulation.com.phishing_simulation_system.support.ConsoleTestReporter.class)
class CampaignLifecycleTest {
    TwoOrganizationFixture db;
    JpaUnitOfWork work;
    OrganizationRepository repository;
    ActorContext actor;
    long org, id;
    Instant start, end;

    @BeforeEach
    void setup() {
        db = new TwoOrganizationFixture();
        work = new JpaUnitOfWork(db.factory);
        repository = new JpaOrganizationRepository(work);
        org = work.read(em -> em.createQuery("select o.id from Organization o where o.code='a'", Long.class).getSingleResult());
        actor = repository.read(org, s -> ActorContext.from(s.findByOrganizationAndEmail("analyst@a.example.invalid").orElseThrow()));
        Campaign c = read();
        id = c.getId();
        start = c.getSchedule().getStartsAt();
        end = c.getSchedule().getEndsAt();
    }

    @AfterEach
    void close() {
        db.close();
    }

    Campaign read() {
        return repository.read(org, s -> s.findForAnalyst(actor.userId()).getFirst());
    }

    AnalystSimulationService service(Instant now) {
        return new AnalystSimulationService(repository, actor, Clock.fixed(now, ZoneOffset.UTC));
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Kampanija paleidžiama tik leistinu laiku; sustabdymas ir pratęsimas nesukuria pakartotinių siuntimo darbų")
    @org.junit.jupiter.api.Tag("ĮPRASTAS")
    void explicitTransitionsWindowAndInitialHandoffAreSingleUse() {
        AtomicInteger jobs = new AtomicInteger();
        var lifecycle = new AnalystSimulationService(repository, actor, Clock.fixed(start, ZoneOffset.UTC),
                (scope, c, now) -> jobs.addAndGet(c.getTargets().size()));
        var targets = read().getTargets().stream().map(CampaignResult::getId).sorted().toList();
        assertThrows(IllegalStateException.class, () -> service(start.minusNanos(1)).start(id));
        assertThrows(IllegalStateException.class, () -> service(end).start(id));
        assertThrows(IllegalStateException.class, () -> lifecycle.resume(id));
        lifecycle.start(id);
        assertEquals(targets.size(), jobs.get());
        assertThrows(IllegalStateException.class, () -> lifecycle.start(id));
        lifecycle.pause(id);
        assertThrows(IllegalStateException.class, () -> lifecycle.pause(id));
        assertThrows(IllegalStateException.class, () -> lifecycle.start(id));
        assertThrows(IllegalStateException.class, () -> service(start.minusNanos(1)).resume(id));
        assertThrows(IllegalStateException.class, () -> service(end).resume(id));
        lifecycle.resume(id);
        assertEquals(targets, read().getTargets().stream().map(CampaignResult::getId).sorted().toList());
        assertEquals(targets.size(), jobs.get());
        lifecycle.complete(id);
        assertThrows(IllegalStateException.class, () -> lifecycle.complete(id));
        assertThrows(IllegalStateException.class, () -> lifecycle.start(id));
        assertThrows(IllegalStateException.class, () -> lifecycle.resume(id));
        assertEquals(CampaignCompletionReason.ADMINISTRATIVE_COMPLETION, read().getCompletionReason());
        assertEquals(start, read().getCompletedAt());
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Dviem užklausoms vienu metu paleidžiant tą pačią kampaniją, siuntimo darbų perdavimas įvyksta tik vieną kartą")
    @org.junit.jupiter.api.Tag("KONFLIKTINIS")
    void concurrentStartsOnlyInvokeHandoffOnce() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        var lifecycle = new AnalystSimulationService(repository, actor, Clock.fixed(start, ZoneOffset.UTC),
                (scope, c, now) -> calls.incrementAndGet());
        race(() -> lifecycle.start(id), () -> lifecycle.start(id));
        assertEquals(1, calls.get());
        assertEquals(CampaignStatus.ACTIVE, read().getStatus());
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Kampanijos be gavėjų negalima nei paleisti, nei pratęsti")
    @org.junit.jupiter.api.Tag("KLAIDOS")
    void emptyCampaignCannotStartOrResume() {
        long emptyId = work.inTransaction(em -> {
            Campaign original = em.find(Campaign.class, id);
            Campaign empty = new Campaign("Empty", original.getTemplate(), original.getManager(), original.getAnalyst(),
                    original.getSchedule(), original.getCreatedAt());
            em.persist(empty);
            return empty.getId();
        });
        assertThrows(IllegalStateException.class, () -> service(start).start(emptyId));
        work.inTransaction(em -> {
            em.find(Campaign.class, emptyId).setStatus(CampaignStatus.PAUSED);
            return null;
        });
        assertThrows(IllegalStateException.class, () -> service(start).resume(emptyId));
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Nepavykus perduoti siuntimo darbų, kampanija lieka juodraščiu ir išsiuntimo žymos neišsaugomos")
    @org.junit.jupiter.api.Tag("KLAIDOS")
    void handoffFailureRollsBackFlushedStateAndLocalWrites() {
        var lifecycle = new AnalystSimulationService(repository, actor, Clock.fixed(start, ZoneOffset.UTC), (scope, c, now) -> {
            c.getTargets().getFirst().markSent(now);
            scope.saveCampaign(c);
            throw new IllegalStateException("job insertion failed");
        });
        assertThrows(IllegalStateException.class, () -> lifecycle.start(id));
        assertEquals(CampaignStatus.DRAFT, read().getStatus());
        assertTrue(read().getTargets().stream().allMatch(r -> r.getSentAt() == null));
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Sustabdymas, pratęsimas ir užbaigimas išsaugo įvykių istoriją bei nustatytus rezultatus; nebaigtos simuliacijos atšaukiamos")
    @org.junit.jupiter.api.Tag("ĮPRASTAS")
    void pauseResumeAndManualClosurePreserveHistoryAndOutcomes() {
        service(start).start(id);
        var ids = read().getTargets().stream().map(CampaignResult::getId).sorted().toList();
        repository.inTransaction(org, s -> {
            CampaignResult first = s.lockResult(id, ids.get(0));
            CampaignResult second = s.lockResult(id, ids.get(1));
            first.markSent(start);
            second.markSent(start);
            return null;
        });
        var observations = new SimulationObservationService(repository, Clock.fixed(start, ZoneOffset.UTC));
        observations.record(org, id, ids.get(0), SimulationEventType.REPORTED, "test", "winner");
        observations.record(org, id, ids.get(1), SimulationEventType.REPLIED, "test", "reply");
        service(start).pause(id);
        service(start).resume(id);
        assertEquals(1, repository.read(org, s -> s.events(id, ids.get(1))).size());
        service(start.plusSeconds(1)).complete(id);
        Campaign c = read();
        assertEquals(CampaignCompletionReason.ADMINISTRATIVE_COMPLETION, c.getCompletionReason());
        assertEquals(SimulationOutcome.SUCCESSFUL_DETECTION, c.getTargets().stream().filter(r -> r.getId().equals(ids.get(0))).findFirst().orElseThrow().getOutcome());
        assertEquals(SimulationState.CANCELLED, c.getTargets().stream().filter(r -> r.getId().equals(ids.get(1))).findFirst().orElseThrow().getState());
        assertEquals(SimulationOutcome.UNDETERMINED, c.getTargets().stream().filter(r -> r.getId().equals(ids.get(1))).findFirst().orElseThrow().getOutcome());
        assertEquals(1, repository.read(org, s -> s.events(id, ids.get(1))).size());
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Užbaigiant pasibaigusią kampaniją, išsiųstos simuliacijos gauna rezultatą „neatsakyta“, o neišsiųstos lieka be įvertinimo")
    @org.junit.jupiter.api.Tag("RIBINIS")
    void exactExpiryClosesSentAndUnsentAtomically() {
        service(start).start(id);
        long result = read().getTargets().getFirst().getId();
        repository.inTransaction(org, s -> {
            s.lockResult(id, result).markSent(start);
            return null;
        });
        service(end.plusSeconds(5)).complete(id);
        Campaign c = read();
        assertEquals(end, c.getCompletedAt());
        assertEquals(CampaignCompletionReason.SCHEDULED_EXPIRY, c.getCompletionReason());
        for (CampaignResult r : c.getTargets()) {
            assertEquals(r.getId() == result ? end : end.plusSeconds(5), r.getCompletedAt());
            assertEquals(r.getId() == result ? SimulationOutcome.NO_RESPONSE : SimulationOutcome.UNDETERMINED, r.getOutcome());
        }
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Nepavykus užbaigti kampanijos, ji lieka aktyvi ir nė viena simuliacija neužbaigiama")
    @org.junit.jupiter.api.Tag("KLAIDOS")
    void failedCompletionNeverPartiallyClosesResults() {
        service(start).start(id);
        long result = read().getTargets().getLast().getId();
        repository.inTransaction(org, s -> {
            s.lockResult(id, result).markSent(start.plusSeconds(10));
            return null;
        });
        assertThrows(IllegalArgumentException.class, () -> service(start).complete(id));
        assertEquals(CampaignStatus.ACTIVE, read().getStatus());
        assertNull(read().getCompletedAt());
        assertTrue(read().getTargets().stream().allMatch(r -> r.getCompletedAt() == null));
    }

    void race(Runnable first, Runnable second) throws Exception {
        CountDownLatch ready = new CountDownLatch(2), go = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            List<Future<?>> tasks = new ArrayList<>();
            for (Runnable action : List.of(first, second))
                tasks.add(executor.submit(() -> {
                    ready.countDown();
                    try {
                        assertTrue(go.await(10, TimeUnit.SECONDS));
                        action.run();
                    } catch (IllegalStateException expectedConflict) { /* losing stale transition */ } catch (
                            InterruptedException e) {
                        throw new AssertionError(e);
                    }
                }));
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            go.countDown();
            for (var task : tasks) task.get(20, TimeUnit.SECONDS);
        }
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Vienalaikės paleidimo, stabdymo, užbaigimo ir pratęsimo užklausos nesugadina būsenos; užbaigta kampanija nebeatnaujinama")
    @org.junit.jupiter.api.Tag("KONFLIKTINIS")
    void concurrentStartPauseAndCompleteResumeSerialize() throws Exception {
        var lifecycle = service(start);
        race(() -> lifecycle.start(id), () -> lifecycle.pause(id));
        assertTrue(Set.of(CampaignStatus.ACTIVE, CampaignStatus.PAUSED).contains(read().getStatus()));
        if (read().getStatus() == CampaignStatus.ACTIVE) lifecycle.pause(id);
        race(() -> lifecycle.complete(id), () -> lifecycle.resume(id));
        assertEquals(CampaignStatus.COMPLETED, read().getStatus());
        assertTrue(read().getTargets().stream().allMatch(r -> r.getCompletedAt() != null));
    }
}
