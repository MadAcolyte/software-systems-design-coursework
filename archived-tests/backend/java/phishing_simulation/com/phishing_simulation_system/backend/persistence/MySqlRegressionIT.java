package phishing_simulation.com.phishing_simulation_system.backend.persistence;

import phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext;
import phishing_simulation.com.phishing_simulation_system.service.campaign.SimulationObservationService;

import org.junit.jupiter.api.Test;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.*;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

/** Failsafe only. The supplied empty schema is retained for inspection, never dropped or cleaned. */
class MySqlRegressionIT {
    @Test void migrationsConstraintsLocksRollbackAndRestart() throws Exception {
        verifyDedicatedServer("MVP_MYSQL_TEST_");
    }
    static void verifyDedicatedServer(String prefix) throws Exception {
        // Validate the target before opening any connection or issuing migration DDL.
        var settings = new MvpDatabaseSettings(System.getenv(prefix+"URL"),
                System.getenv(prefix+"USER"), System.getenv(prefix+"PASSWORD"));
        settings.requireTestSchema();
        assertEquals(prefix.contains("MARIADB"),settings.isMariaDb(),"Use the matching server and JDBC driver");
        // Empty -> latest, rerun on populated schema, ownership FK/unique constraints, scoped queries.
        MvpPersistenceTest.verifyDedicatedDatabase(prefix);
        try (var factory = MvpPersistence.open(settings)) {
            verifyTransactionsAndRecovery(factory);
        }
        // Close the pool and reopen it: recovery must be durable across persistence contexts.
        try (var factory = MvpPersistence.open(settings)) {
            var tx = new JpaUnitOfWork(factory);
            assertEquals(1L, tx.read(em -> ((Number)em.createNativeQuery(
                    "select count(*) from OutboundJob where state='UNCERTAIN'").getSingleResult()).longValue()).longValue());
            assertEquals(3L, tx.read(em -> ((Number)em.createNativeQuery(
                    "select count(*) from OutboundJob").getSingleResult()).longValue()).longValue());
        }
    }

    static void verifyTransactionsAndRecovery(jakarta.persistence.EntityManagerFactory factory) throws Exception {
        var tx = new JpaUnitOfWork(factory);
        var orgs = new JpaOrganizationRepository(tx);
        var jobs = new JpaDurableWorkRepository(tx);
        var actor = tx.read(em -> ActorContext.from(em.createQuery(
                "from User where seedKey='demo-a-analyst'", phishing_simulation.com.phishing_simulation_system.domain.identity.User.class).getSingleResult()));
        var campaign = orgs.read(actor.organizationId(), s -> s.findForAnalyst(actor.userId()).getFirst());
        var now = campaign.getSchedule().getStartsAt();
        var scope = new Scope(actor.organizationId(), campaign.getId(), campaign.getTargets().get(1).getId());
        orgs.inTransaction(scope.organizationId(), s -> {
            var c = s.requireAnalystCampaign(actor, scope.campaignId());
            s.createInitialJobs(c, now); s.createInitialJobs(c, now); return null;
        });
        // A competing connection must wait for the actual database row lock to be released.
        var entered = new CountDownLatch(1);
        try (var owner = factory.createEntityManager(); var pool = Executors.newSingleThreadExecutor()) {
            owner.getTransaction().begin();
            owner.find(CampaignResult.class, scope.simulationId(), jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
            var waiter = pool.submit(() -> tx.inTransaction(em -> {
                entered.countDown();
                em.find(CampaignResult.class, scope.simulationId(), jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
                return true;
            }));
            try {
                assertTrue(entered.await(10, TimeUnit.SECONDS));
                assertThrows(TimeoutException.class, () -> waiter.get(250, TimeUnit.MILLISECONDS));
            } finally { owner.getTransaction().rollback(); }
            assertTrue(waiter.get(10, TimeUnit.SECONDS));
        }
        var observations = new SimulationObservationService(orgs, Clock.fixed(now, ZoneOffset.UTC));
        assertThrows(IllegalStateException.class, () -> tx.inTransaction(em -> {
            observations.record(scope.organizationId(), scope.campaignId(), scope.simulationId(), SimulationEventType.OPENED, "mysql", "rollback");
            em.flush(); throw new IllegalStateException("injected interruption");
        }));
        assertTrue(orgs.read(scope.organizationId(), s -> s.events(scope.campaignId(), scope.simulationId())).isEmpty());
        var job = jobs.jobs(scope).getFirst();
        assertThrows(RuntimeException.class, () -> tx.inTransaction(em -> em.createNativeQuery(
                "insert into OutboundJob (id,organization_id,simulation_id,initial_simulation_id,recipient,subject_snapshot,body_snapshot,message_id,created_at,updated_at) " +
                "select :newId,organization_id,simulation_id,initial_simulation_id,recipient,subject_snapshot,body_snapshot,:messageId,created_at,updated_at from OutboundJob where id=:id")
                .setParameter("newId",UUID.randomUUID().toString()).setParameter("messageId","<duplicate-mysql@example.invalid>")
                .setParameter("id",job.id()).executeUpdate()));
        long foreignOrg=tx.read(em -> em.createQuery("select o.id from Organization o where o.code='b'",Long.class).getSingleResult());
        assertThrows(RuntimeException.class, () -> tx.inTransaction(em -> em.createNativeQuery(
                "update OutboundJob set organization_id=:org where id=:id")
                .setParameter("org",foreignOrg).setParameter("id",job.id()).executeUpdate()));
        assertEquals(job,jobs.job(scope,job.id()).orElseThrow());
        jobs.prepare(scope, job.id(), job.subject(), job.body(), "<mysql-parent@example.invalid>", now);
        AtomicInteger sends = new AtomicInteger();
        class Crash extends Error { }
        assertThrows(Crash.class, () -> new DurableDispatcher(tx, jobs, Clock.fixed(now, ZoneOffset.UTC), point -> {
            if (point == DurableDispatcher.CrashPoint.AFTER_PROVIDER) throw new Crash();
        }).dispatch(scope, job.id(), persisted -> {
            tx.requireOutsideTransaction(); sends.incrementAndGet();
            return new DurableDispatcher.Receipt("mysql-fake", "accepted", "thread");
        }));
        var restarted = new JpaDurableWorkRepository(new JpaUnitOfWork(factory));
        assertEquals(1, restarted.recover(scope, now.plusSeconds(120)));
        assertEquals(Delivery.UNCERTAIN, restarted.job(scope, job.id()).orElseThrow().state());
        assertNull(restarted.job(scope, job.id()).orElseThrow().sentAt());
        assertFalse(new DurableDispatcher(tx, restarted, Clock.fixed(now.plusSeconds(121), ZoneOffset.UTC), p -> {})
                .dispatch(scope, job.id(), persisted -> { sends.incrementAndGet(); fail("Duplicate send"); return null; }));
        assertEquals(1, sends.get());
        assertEquals(1, restarted.job(scope, job.id()).orElseThrow().attempts());
        assertEquals(SimulationOutcome.UNDETERMINED, orgs.read(scope.organizationId(), s -> s.result(scope.campaignId(), scope.simulationId()).orElseThrow()).outcome());
    }
}
