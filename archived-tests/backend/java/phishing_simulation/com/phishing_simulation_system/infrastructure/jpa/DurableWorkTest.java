package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext;
import phishing_simulation.com.phishing_simulation_system.service.campaign.AnalystSimulationService;
import phishing_simulation.com.phishing_simulation_system.service.exception.ResourceNotFoundException;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import phishing_simulation.com.phishing_simulation_system.domain.repository.*;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.*;
import phishing_simulation.com.phishing_simulation_system.domain.communication.*;
import phishing_simulation.com.phishing_simulation_system.support.TwoOrganizationFixture;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.WorkSql.*;

class DurableWorkTest {
    TwoOrganizationFixture db;
    JpaUnitOfWork tx;
    JpaDurableWorkRepository jobs;
    OrganizationRepository organizations;
    MailboxWorkStore mailbox;
    Scope scope;
    ActorContext actor;
    Instant now;
    AnalystSimulationService lifecycle;

    @BeforeEach void setup() {
        db = new TwoOrganizationFixture(); tx = new JpaUnitOfWork(db.factory);
        jobs = new JpaDurableWorkRepository(tx); organizations = new JpaOrganizationRepository(tx); mailbox = new MailboxWorkStore(tx);
        long org = tx.read(em -> em.createQuery("select o.id from Organization o where o.code='a'",Long.class).getSingleResult());
        actor = organizations.read(org,s -> ActorContext.from(s.findByOrganizationAndEmail("analyst@a.example.invalid").orElseThrow()));
        Campaign c = organizations.read(org,s -> s.findForAnalyst(actor.userId()).getFirst());
        now = c.getSchedule().getStartsAt();
        scope = new Scope(org,c.getId(),c.getTargets().getFirst().getId());
        lifecycle = new AnalystSimulationService(organizations,actor,Clock.fixed(now,ZoneOffset.UTC));
        lifecycle.start(scope.campaignId());
        mailbox.register("shared",now);
    }
    @AfterEach void close() { db.close(); }
    Job initial() { return jobs.jobs(scope).getFirst(); }
    Job ready() { var j = initial(); return jobs.prepare(scope,j.id(),j.subject(),j.body(),"<parent@example.invalid>",now); }
    Input inbound(String gmail) {
        mailbox.checkpoint("shared",mailbox.cursor("shared").version(),gmail,List.of(new MailboxWorkStore.Received(
                gmail,"thread","<"+gmail+"@example.invalid>",initial().messageId(),initial().recipient(),"Re: subject","employee input",now)),now);
        return jobs.accept(scope,"shared",gmail);
    }
    Input input() { return jobs.commitInput(scope,inbound("reply").id(),now); }
    long count(String table) { return tx.read(em -> ((Number)rows(em,"select count(*) as n from "+table).getFirst().get("n")).longValue()); }
    static class Crash extends Error {}

    @Test void activationSnapshotsAndDatabaseUniqueness() throws Exception {
        assertEquals(3,count("OutboundJob"));
        var saved = initial();
        organizations.inTransaction(scope.organizationId(),s -> {
            Campaign c = s.requireAnalystCampaign(actor,scope.campaignId());
            c.getTargets().stream().map(CampaignResult::getId).sorted().forEach(id -> s.lockResult(c.getId(),id));
            s.createInitialJobs(c,now); s.createInitialJobs(c,now);
            c.getTemplate().updateDetails("changed","changed","changed","http://localhost",1);
            return null;
        });
        assertEquals(3,count("OutboundJob"));
        assertEquals(saved,initial());
        assertThrows(RuntimeException.class,() -> tx.inTransaction(em -> update(em,
                "insert into OutboundJob(id,organization_id,simulation_id,initial_simulation_id,recipient,subject_snapshot,body_snapshot,message_id,created_at,updated_at) values(?,?,?,?,?,?,?,?,?,?)",
                UUID.randomUUID().toString(),scope.organizationId(),scope.simulationId(),scope.simulationId(),saved.recipient(),"s","b","<duplicate>",now,now)));
        assertEquals(3,count("OutboundJob"));
    }

    @Test void concurrentClaimsOnlyOneOwnerAndExpiredPossibleSendNeverRetries() throws Exception {
        Job j = ready();
        var claims = race(() -> jobs.claim(scope,j.id(),now,Duration.ofSeconds(10)),
                () -> new JpaDurableWorkRepository(new JpaUnitOfWork(db.factory)).claim(scope,j.id(),now,Duration.ofSeconds(10)));
        assertEquals(1,claims.stream().filter(Optional::isPresent).count());
        Claim winner = claims.stream().flatMap(Optional::stream).findFirst().orElseThrow();
        var restarted = new JpaDurableWorkRepository(new JpaUnitOfWork(db.factory));
        assertEquals(0,restarted.recover(scope,now.plusSeconds(9)));
        assertEquals(1,restarted.recover(scope,now.plusSeconds(10)));
        assertEquals(Delivery.UNCERTAIN,restarted.job(scope,j.id()).orElseThrow().state());
        assertTrue(restarted.claim(scope,j.id(),now.plusSeconds(11),Duration.ofSeconds(10)).isEmpty());
        assertThrows(IllegalStateException.class,() -> restarted.confirm(winner,"shared","sent","thread",now.plusSeconds(11)));
        assertThrows(IllegalStateException.class,() -> jobs.failPending(scope,j.id(),"failed",now));
        assertThrows(IllegalStateException.class,() -> lifecycle.complete(scope.campaignId()));
        assertEquals(CampaignStatus.ACTIVE,organizations.read(scope.organizationId(),s -> s.campaign(scope.campaignId()).orElseThrow().getStatus()));
        assertEquals(1,initial().attempts());
    }

    @ParameterizedTest @EnumSource(DurableDispatcher.CrashPoint.class)
    void restartAtEachSendBoundary(DurableDispatcher.CrashPoint point) {
        Job j = ready(); AtomicInteger calls = new AtomicInteger();
        var dispatcher = new DurableDispatcher(tx,jobs,Clock.fixed(now,ZoneOffset.UTC),p -> { if (p == point) throw new Crash(); });
        assertThrows(Crash.class,() -> dispatcher.dispatch(scope,j.id(),job -> {
            assertFalse(tx.<Boolean>read(em -> em.getTransaction().isActive()));
            assertEquals(Delivery.SENDING,jobs.job(scope,job.id()).orElseThrow().state());
            calls.incrementAndGet(); return new DurableDispatcher.Receipt("shared","gmail-sent","thread");
        }));
        var restartedTx = new JpaUnitOfWork(db.factory);
        var restarted = new JpaDurableWorkRepository(restartedTx);
        restarted.recover(scope,now.plusSeconds(120));
        assertEquals(point == DurableDispatcher.CrashPoint.AFTER_CONFIRM ? Delivery.SENT : Delivery.UNCERTAIN,
                restarted.job(scope,j.id()).orElseThrow().state());
        assertFalse(new DurableDispatcher(restartedTx,restarted,Clock.fixed(now.plusSeconds(121),ZoneOffset.UTC),p -> {})
                .dispatch(scope,j.id(),job -> { calls.incrementAndGet(); throw new AssertionError("duplicate send"); }));
        assertEquals(point == DurableDispatcher.CrashPoint.AFTER_CLAIM ? 0 : 1,calls.get());
    }

    @Test void unknownProviderFailureIsUncertainAndDispatchRejectsOuterTransaction() {
        Job j = ready();
        var dispatcher = new DurableDispatcher(tx,jobs,Clock.fixed(now,ZoneOffset.UTC),p -> {});
        assertThrows(IllegalStateException.class,() -> tx.inTransaction(em -> dispatcher.dispatch(scope,j.id(),job -> null)));
        assertFalse(dispatcher.dispatch(scope,j.id(),job -> { throw new java.io.IOException("lost receipt"); }));
        assertEquals(Delivery.UNCERTAIN,initial().state());
        assertNull(initial().sentAt());
    }

    @Test void inputAndValidatedCandidateSurviveRestartWithoutDuplicateMessagesOrReplies() throws Exception {
        var in = inbound("reply");
        var inputs = race(() -> jobs.commitInput(scope,in.id(),now),() -> jobs.commitInput(scope,in.id(),now));
        assertEquals(inputs.get(0).chatMessageId(),inputs.get(1).chatMessageId());
        assertEquals(1,count("ChatMessage")); assertEquals(1,count("Conversation"));
        var ai = jobs.claimInput(scope,in.id(),now,Duration.ofSeconds(30)).orElseThrow();
        assertTrue(jobs.claimInput(scope,in.id(),now,Duration.ofSeconds(30)).isEmpty());
        var validated = jobs.completeAi(scope,in.id(),ai.claimToken(),"validated candidate","all true",true,null,now).orElseThrow();
        var restarted = new JpaDurableWorkRepository(new JpaUnitOfWork(db.factory));
        assertEquals(validated,restarted.completeAi(scope,in.id(),ai.claimToken(),"new candidate","new review",true,null,now).orElseThrow());
        assertEquals(Stage.VALIDATED,restarted.commitInput(scope,in.id(),now).stage());
        assertTrue(restarted.claimInput(scope,in.id(),now,Duration.ofSeconds(30)).isEmpty());
        assertEquals(1,count("ChatMessage")); assertEquals(1,count("AiAttempt")); assertEquals(4,count("OutboundJob"));
        assertNull(validated.sentAt()); assertNull(validated.validatedAt());
        assertEquals(Delivery.PENDING,validated.state());
        assertThrows(RuntimeException.class,() -> tx.inTransaction(em -> update(em,
                "insert into OutboundJob(id,organization_id,simulation_id,inbound_id,recipient,subject_snapshot,body_snapshot,message_id,created_at,updated_at) values(?,?,?,?,?,?,?,?,?,?)",
                UUID.randomUUID().toString(),scope.organizationId(),scope.simulationId(),in.id(),"recipient","s","b","<duplicate-reply>",now,now)));
    }

    @Test void expiredAiLeasePreservesInputAndRequiresExplicitRetry() {
        Input in = input();
        var first = jobs.claimInput(scope,in.id(),now,Duration.ofSeconds(5)).orElseThrow();
        assertEquals(1,jobs.recover(scope,now.plusSeconds(5)));
        assertTrue(jobs.claimInput(scope,in.id(),now.plusSeconds(5),Duration.ofSeconds(30)).isEmpty());
        assertThrows(IllegalStateException.class,() ->
                jobs.completeAi(scope,in.id(),first.claimToken(),"stale","true",true,null,now.plusSeconds(6)));
        assertEquals(1,count("AiAttempt")); assertEquals(1,count("ChatMessage"));
        assertEquals("FAILED",jobs.inputs(scope).getFirst().aiStatus());
        assertEquals(Stage.INPUT_COMMITTED,jobs.inputs(scope).getFirst().stage());
        assertEquals(3,count("OutboundJob"));
    }

    @Test void simulationClaimsSerializeAiAndDeliveryAcrossDifferentInputs() {
        Job outbound = ready();
        Input first = input();
        Input second = jobs.commitInput(scope,inbound("reply-two").id(),now);
        var claim = jobs.claimInput(scope,first.id(),now,Duration.ofSeconds(30)).orElseThrow();
        assertTrue(jobs.claimInput(scope,second.id(),now,Duration.ofSeconds(30)).isEmpty());
        assertTrue(jobs.claim(scope,outbound.id(),now,Duration.ofSeconds(30)).isEmpty());
        jobs.completeAi(scope,first.id(),claim.claimToken(),"rejected","false",false,"review rejected",now);
        assertTrue(jobs.claim(scope,outbound.id(),now,Duration.ofSeconds(30)).isPresent());
        assertTrue(jobs.claimInput(scope,second.id(),now,Duration.ofSeconds(30)).isEmpty());
        jobs.recover(scope,now.plusSeconds(30));
        assertTrue(jobs.claimInput(scope,second.id(),now.plusSeconds(30),Duration.ofSeconds(30)).isEmpty());
    }

    @Test void quarantineCursorDedupeAndTenantBoundaries() {
        var message = new MailboxWorkStore.Received("one","t","<one>",null,"unmatched@example.invalid","subject","body",now);
        mailbox.checkpoint("shared",0,"cursor1",List.of(message,message),now);
        mailbox.checkpoint("shared",1,"cursor2",List.of(message),now);
        assertEquals(1,count("InboundWork")); assertEquals(1,count("ProviderMessageIdentity"));
        var quarantined = new MailboxWorkStore(new JpaUnitOfWork(db.factory)).quarantine("shared",20);
        assertEquals(1,quarantined.size()); assertEquals(message,quarantined.getFirst().message());
        assertTrue(jobs.inputs(scope).isEmpty());
        assertThrows(IllegalStateException.class,() -> mailbox.checkpoint("shared",0,"stale",List.of(message),now));
        assertEquals(new MailboxWorkStore.Cursor("cursor2",2),mailbox.cursor("shared"));
        // Deliberately invalid attribution fails both the scoped adapter and raw database constraints.
        Scope foreign = new Scope(scope.organizationId()+1,scope.campaignId(),scope.simulationId());
        assertThrows(ResourceNotFoundException.class,() -> jobs.accept(foreign,"shared","one"));
        assertThrows(ResourceNotFoundException.class,() -> jobs.job(foreign,initial().id()));
        assertThrows(RuntimeException.class,() -> tx.inTransaction(em -> update(em,
                "update InboundWork set organization_id=?,simulation_id=?,stage='ACCEPTED'",foreign.organizationId(),scope.simulationId())));
        assertTrue(jobs.inputs(scope).isEmpty());
        Input accepted = jobs.accept(scope,"shared","one");
        assertEquals(accepted,jobs.accept(scope,"shared","one"));
        assertTrue(mailbox.quarantine("shared",20).isEmpty());
        assertEquals(3,mailbox.discover(20).size());
        Scope wrongParent = new Scope(scope.organizationId(),scope.campaignId()+1,scope.simulationId());
        assertThrows(ResourceNotFoundException.class,() -> jobs.inputs(wrongParent));
    }
    @Test void polledMessagesCreateOneScopedProcessingOpportunityAndIgnoredMailCannotReachAi() {
        var message = new MailboxWorkStore.Received("employee","thread","<employee@example.invalid>",null,
                initial().recipient(),"Reply","employee input",now);
        mailbox.checkpoint("shared",0,"safe",List.of(message,message),now);
        var accepted = jobs.accept(scope,"shared","employee");
        jobs.commitInput(scope,accepted.id(),now);
        // A new repository after replay resumes the same durable input and ChatMessage.
        mailbox.checkpoint("shared",1,"next",List.of(message),now);
        var restarted = new JpaDurableWorkRepository(new JpaUnitOfWork(db.factory));
        var replayed = restarted.accept(scope,"shared","employee");
        restarted.commitInput(scope,replayed.id(),now);
        assertEquals(accepted.id(),replayed.id()); assertEquals(1,count("ChatMessage"));
        assertEquals(1,jobs.inputs(scope).size());
        assertTrue(restarted.claimInput(scope,accepted.id(),now,Duration.ofSeconds(30)).isPresent());
        assertTrue(jobs.claimInput(scope,accepted.id(),now,Duration.ofSeconds(30)).isEmpty());
        for (String reason : List.of("AUTOMATIC_REPLY","APPLICATION_OUTGOING","MALFORMED_MIME")) {
            var ignored = new MailboxWorkStore.Received(reason,"t","<"+reason+"@example.invalid>",null,
                    "mailer@example.invalid","auto","automatic",now,reason,null,null,null,
                    reason.equals("MALFORMED_MIME") ? "REVIEW" : "IGNORED");
            mailbox.checkpoint("shared",mailbox.cursor("shared").version(),"next",List.of(ignored),now);
            assertThrows(IllegalStateException.class,() -> jobs.accept(scope,"shared",reason));
        }
        assertEquals(1,count("AiAttempt")); assertEquals(1,count("ChatMessage"));
        assertThrows(RuntimeException.class,() -> tx.inTransaction(em -> update(em,
                "update InboundWork set organization_id=?,simulation_id=?,stage='ACCEPTED' where gmail_id='AUTOMATIC_REPLY'",
                scope.organizationId(),scope.simulationId())));
        assertEquals(1,jobs.inputs(scope).size());
        Scope other = tx.read(em -> {
            var r = rows(em,"select r.id,r.organization_id,r.campaign_id from CampaignResult r where r.organization_id<>? limit 1",
                    scope.organizationId()).getFirst();
            return new Scope(((Number)r.get("organization_id")).longValue(),((Number)r.get("campaign_id")).longValue(),((Number)r.get("id")).longValue());
        });
        assertTrue(jobs.inputs(other).isEmpty());
        assertThrows(ResourceNotFoundException.class,() -> jobs.accept(other,"shared","employee"));
        Job sent = ready();
        // Matching request/observed RFC ID or provider ID is restricted infrastructure evidence.
        tx.inTransaction(em -> { update(em,"update OutboundJob set request_mailbox_id=?,observed_message_id=? where id=?",
                "shared","<observed@example.invalid>",sent.id()); return null; });
        assertTrue(mailbox.isOutgoing("shared","unseen",sent.messageId()));
        assertTrue(mailbox.isOutgoing("shared","unseen","<observed@example.invalid>"));
        assertFalse(mailbox.isOutgoing("other","unseen",sent.messageId()));
    }

    @Test void prepareIsImmutableAndPauseTerminalAndLeaseLimitsPreventDispatch() {
        Job j = ready();
        assertEquals(j,jobs.prepare(scope,j.id(),"replacement","replacement",null,now));
        assertThrows(IllegalArgumentException.class,() -> jobs.claim(scope,j.id(),now,Duration.ofMinutes(6)));
        lifecycle.pause(scope.campaignId());
        assertTrue(jobs.claim(scope,j.id(),now,Duration.ofSeconds(10)).isEmpty());
        lifecycle.resume(scope.campaignId());
        lifecycle.complete(scope.campaignId());
        assertTrue(jobs.claim(scope,j.id(),now,Duration.ofSeconds(10)).isEmpty());
        assertEquals(Delivery.PENDING,initial().state());
        jobs.failPending(scope,j.id(),"cancelled before dispatch",now);
        assertEquals(Delivery.FAILED,initial().state());
    }

    @Test void mailboxPageRollbackDoesNotAdvanceCursorOrPartiallyInsert() {
        var good = new MailboxWorkStore.Received("one",null,null,null,"sender","s","b",now);
        var invalid = new MailboxWorkStore.Received("x".repeat(129),null,null,null,"sender","s","b",now);
        assertThrows(RuntimeException.class,() -> mailbox.checkpoint("shared",0,"bad",List.of(good,invalid),now));
        assertEquals(new MailboxWorkStore.Cursor(null,0),mailbox.cursor("shared"));
        assertEquals(0,count("InboundWork")); assertEquals(0,count("ProviderMessageIdentity"));
    }

    @Test void lifecycleWaitsForInFlightDispatchAndCannotDispatchPausedWork() throws Exception {
        Job j = ready();
        var inProvider = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pauseStarted = new CountDownLatch(1);
        var dispatcher = new DurableDispatcher(tx,jobs,Clock.fixed(now,ZoneOffset.UTC),p -> {});
        try (var executor = Executors.newFixedThreadPool(2)) {
            var send = executor.submit(() -> dispatcher.dispatch(scope,j.id(),job -> {
                inProvider.countDown();
                assertTrue(release.await(10,TimeUnit.SECONDS));
                return new DurableDispatcher.Receipt("shared","sent","thread");
            }));
            assertTrue(inProvider.await(10,TimeUnit.SECONDS));
            var pause = executor.submit(() -> { pauseStarted.countDown(); return lifecycle.pause(scope.campaignId()); });
            assertTrue(pauseStarted.await(10,TimeUnit.SECONDS));
            assertThrows(TimeoutException.class,() -> pause.get(100,TimeUnit.MILLISECONDS));
            release.countDown();
            assertTrue(send.get(10,TimeUnit.SECONDS));
            assertEquals(CampaignStatus.PAUSED,pause.get(10,TimeUnit.SECONDS).getStatus());
            assertEquals(Delivery.SENT,initial().state());
            assertEquals(now,initial().sentAt());
        } finally { release.countDown(); }
    }

    private static <T> List<T> race(Callable<T> a, Callable<T> b) throws Exception {
        try (var executor = Executors.newFixedThreadPool(2)) {
            var gate = new CountDownLatch(1);
            var one = executor.submit(() -> { gate.await(); return a.call(); });
            var two = executor.submit(() -> { gate.await(); return b.call(); });
            gate.countDown(); return List.of(one.get(10,TimeUnit.SECONDS),two.get(10,TimeUnit.SECONDS));
        }
    }
}
