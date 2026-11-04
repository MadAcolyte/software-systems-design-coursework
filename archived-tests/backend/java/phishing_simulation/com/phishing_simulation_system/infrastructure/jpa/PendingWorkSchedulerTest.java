package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.service.campaign.CampaignService;
import phishing_simulation.com.phishing_simulation_system.service.messaging.EmailService;
import phishing_simulation.com.phishing_simulation_system.service.messaging.GmailSender;
import phishing_simulation.com.phishing_simulation_system.service.campaign.ScheduleService;
import phishing_simulation.com.phishing_simulation_system.service.campaign.SimulationObservationService;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.time.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import phishing_simulation.com.phishing_simulation_system.backend.scheduling.PendingWorkScheduler;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.*;
import static org.junit.jupiter.api.Assertions.*;
import static phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.WorkSql.*;

class PendingWorkSchedulerTest {
    GmailOutboundTest f;
    @BeforeEach void setup() { f=new GmailOutboundTest(); f.setup(); }
    @AfterEach void close() { f.close(); }
    PendingWorkScheduler scheduler(int batch) {
        var tx=new JpaUnitOfWork(f.db.factory);
        return new PendingWorkScheduler(new ScheduledWorkStore(tx),new JpaDurableWorkRepository(tx),f.clock,batch,
                (scope,id) -> scope.equals(f.scope) && f.service().dispatch(scope,id),null);
    }
    Instant end() { return f.orgs.read(f.scope.organizationId(),s -> s.campaign(f.scope.campaignId()).orElseThrow().getSchedule().getEndsAt()); }
    @ParameterizedTest @ValueSource(strings={"CLICKED","REPORTED"})
    void expiryRacesWithExactEndActionWithoutChangingOutcomeOrSending(String action) throws Exception {
        assertTrue(f.service().dispatch(f.scope,f.initial().id()));
        f.clock.now=end();
        var go=new CountDownLatch(1);
        try (var pool=Executors.newFixedThreadPool(2)) {
            var expiration=pool.submit(() -> { AiOrchestrationTest.await(go); expiry(scheduler(20)); });
            var observation=pool.submit(() -> {
                AiOrchestrationTest.await(go);
                return new SimulationObservationService(f.orgs,f.clock).record(f.scope.organizationId(),f.scope.campaignId(),
                        f.scope.simulationId(),SimulationEventType.valueOf(action),"race",action);
            });
            go.countDown(); expiration.get(20,TimeUnit.SECONDS);
            assertEquals(EventDisposition.LATE,observation.get(20,TimeUnit.SECONDS).disposition());
        }
        assertEquals(SimulationOutcome.NO_RESPONSE,f.result().getOutcome());
        assertEquals(end(),f.result().getCompletedAt()); assertEquals(1,f.gmail.sends);
        assertEquals(1,f.orgs.read(f.scope.organizationId(),s -> s.events(f.scope.campaignId(),f.scope.simulationId())).size());
        assertEquals(3,f.tx.read(em -> rows(em,"select * from OutboundJob").size()).intValue());
    }
    CampaignStatus status() { return f.tx.read(em -> em.find(Campaign.class,f.scope.campaignId()).getStatus()); }
    void expiry(PendingWorkScheduler worker) { for(int i=0;i<10;i++) worker.tickExpiry(); }
    @Test void draftIsNeverLaunchedAndLegacyHookAlsoCancelsExpiredTargets() {
        f.tx.inTransaction(em -> { update(em,"update Campaign set status='DRAFT' where id=?",f.scope.campaignId()); return null; });
        var repo=new JpaCampaignRepository(f.tx);
        var legacy=new ScheduleService(new CampaignService(repo,f.clock),new EmailService((a,b,c) -> fail("Draft send"),repo,f.clock),f.clock);
        var worker=scheduler(20);
        Instant start=f.clock.instant();
        for (var time:new Instant[]{start.minusSeconds(1),start,start.plusSeconds(1)}) {
            f.clock.now=time; worker.tickExpiry(); worker.tickWork();
            assertEquals(0,legacy.process(repo.findAll().stream().filter(c -> c.getId()==f.scope.campaignId()).findFirst().orElseThrow()));
            assertEquals(CampaignStatus.DRAFT,status()); assertEquals(0,f.gmail.sends);
        }
        f.clock.now=end(); expiry(worker); worker.tickWork();
        assertEquals(CampaignStatus.DRAFT,status()); assertEquals(SimulationState.CANCELLED,f.result().getState());
        assertEquals("UNSENT_AT_EXPIRY",f.result().getClosureReason()); assertEquals(Delivery.FAILED,f.initial().state());
        assertEquals("CANCELLED_AT_EXPIRY",f.initial().error()); assertEquals(0,f.gmail.sends);
    }
    @Test void boundariesPauseResumeAndRestartUseExistingJobs() {
        var worker=scheduler(20); String id=f.initial().id();
        Instant start=f.clock.instant(); f.clock.now=start.minusNanos(1); worker.tickWork(); assertEquals(0,f.gmail.sends);
        f.clock.now=start; f.lifecycle.pause(f.scope.campaignId()); worker.tickWork(); assertEquals(0,f.gmail.sends);
        f.lifecycle.resume(f.scope.campaignId()); worker.tickWork(); assertEquals(1,f.gmail.sends); assertEquals(id,f.initial().id());
        f.clock.now=end().minusNanos(1); worker.tickExpiry(); assertFalse(f.result().isCompleted());
        f.lifecycle.pause(f.scope.campaignId()); f.clock.now=end();
        var restarted=scheduler(1); expiry(restarted); restarted.tickWork(); expiry(restarted);
        assertEquals(CampaignStatus.COMPLETED,status()); assertEquals(SimulationOutcome.NO_RESPONSE,f.result().getOutcome());
        assertEquals(1,f.gmail.sends); assertNull(restarted.expiryStatus().failure());
    }
    @Test void conversationOnlyStillExpiresAndPendingReplyIsCancelled() {
        assertTrue(f.service().dispatch(f.scope,f.initial().id()));
        var reply=f.reply("conversation","Please review {{TRAINING_LINK}}");
        f.orgs.inTransaction(f.scope.organizationId(),s -> { s.lockResult(f.scope.campaignId(),f.scope.simulationId()).recordAiEngaged(f.clock.instant()); return null; });
        f.clock.now=end(); expiry(scheduler(20));
        assertEquals(SimulationOutcome.NO_RESPONSE,f.result().getOutcome());
        assertEquals(Delivery.FAILED,f.jobs.job(f.scope,reply.id()).orElseThrow().state()); assertEquals(1,f.gmail.sends);
    }
    @Test void uncertainInitialClosesAsTechnicalAndLateReceiptDoesNotReopen() {
        var initial=f.initial();
        var request=new phishing_simulation.com.phishing_simulation_system.backend.gmail.OutgoingMime("http://localhost:8080")
                .render(initial,f.jobs.mailContext(f.scope,initial.id()),GmailOutboundTest.MAILBOX);
        f.jobs.prepareMail(f.scope,initial.id(),request.subject(),request.body(),request.request(),f.clock.instant());
        var claim=f.jobs.claim(f.scope,initial.id(),f.clock.instant(),Duration.ofMinutes(2)).orElseThrow();
        f.clock.now=end(); var restarted=scheduler(20); restarted.tickWork(); expiry(restarted);
        assertEquals(Delivery.UNCERTAIN,f.initial().state()); assertEquals(SimulationOutcome.UNDETERMINED,f.result().getOutcome());
        assertEquals("DELIVERY_UNRESOLVED_AT_EXPIRY",f.result().getClosureReason()); assertTrue(f.result().isAnalystReviewRequired());
        assertEquals(CampaignStatus.COMPLETED,status());
        f.jobs.confirmMail(claim,new GmailSender.Receipt(GmailOutboundTest.MAILBOX,"late-gmail","late-thread","<late@example.invalid>"),f.clock.instant());
        assertEquals(Delivery.SENT,f.initial().state()); assertNotNull(f.result().getSentAt());
        assertEquals(SimulationState.CANCELLED,f.result().getState()); assertEquals(SimulationOutcome.UNDETERMINED,f.result().getOutcome());
        expiry(restarted); restarted.tickWork(); assertEquals(0,f.gmail.sends);
    }
    @ParameterizedTest @ValueSource(strings={"click","report"})
    void lateEventsEnforceExpiryWithoutTicksAndTerminalEventsSurviveTicks(String action) {
        assertTrue(f.service().dispatch(f.scope,f.initial().id()));
        var type=action.equals("click") ? SimulationEventType.CLICKED : SimulationEventType.REPORTED;
        var observations=new SimulationObservationService(f.orgs,f.clock);
        observations.record(f.scope.organizationId(),f.scope.campaignId(),f.scope.simulationId(),type,"test","early");
        var outcome=f.result().getOutcome(); f.clock.now=end();
        observations.record(f.scope.organizationId(),f.scope.campaignId(),f.scope.simulationId(),type,"test","late");
        expiry(scheduler(1)); assertEquals(outcome,f.result().getOutcome());
    }
    @ParameterizedTest @ValueSource(strings={"click","report"})
    void exactEndEventExpiresUnresolvedResultWithoutAnyScheduler(String action) {
        assertTrue(f.service().dispatch(f.scope,f.initial().id())); f.clock.now=end();
        new SimulationObservationService(f.orgs,f.clock).record(f.scope.organizationId(),f.scope.campaignId(),f.scope.simulationId(),
                action.equals("click") ? SimulationEventType.CLICKED : SimulationEventType.REPORTED,"test","no-tick");
        assertEquals(SimulationOutcome.NO_RESPONSE,f.result().getOutcome());
        expiry(scheduler(20)); assertEquals(SimulationOutcome.NO_RESPONSE,f.result().getOutcome());
    }
    @ParameterizedTest @ValueSource(strings={"click","report"})
    void exactEndEventAndExpiryCompeteUnderSharedLocks(String action) throws Exception {
        assertTrue(f.service().dispatch(f.scope,f.initial().id())); f.clock.now=end();
        var worker=scheduler(20);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var tick=pool.submit(worker::tickExpiry);
            var event=pool.submit(() -> new SimulationObservationService(f.orgs,f.clock).record(f.scope.organizationId(),f.scope.campaignId(),f.scope.simulationId(),
                    action.equals("click") ? SimulationEventType.CLICKED : SimulationEventType.REPORTED,"test","at-end"));
            tick.get(10,TimeUnit.SECONDS); event.get(10,TimeUnit.SECONDS);
        }
        assertEquals(SimulationOutcome.NO_RESPONSE,f.result().getOutcome());
    }
    @Test void expiryWaitsForInflightSendThenRecordsConfirmedNonresponse() throws Exception {
        var entered=new CountDownLatch(1); var release=new CountDownLatch(1);
        f.gmail.afterSend=() -> { entered.countDown(); AiOrchestrationTest.await(release); };
        try(var pool=Executors.newFixedThreadPool(2)) {
            var send=pool.submit(() -> f.service().dispatch(f.scope,f.initial().id()));
            AiOrchestrationTest.await(entered); f.clock.now=end();
            var tick=pool.submit(() -> expiry(scheduler(20)));
            release.countDown(); assertTrue(send.get(10,TimeUnit.SECONDS)); tick.get(10,TimeUnit.SECONDS);
        }
        assertEquals(Delivery.SENT,f.initial().state()); assertEquals(SimulationOutcome.NO_RESPONSE,f.result().getOutcome()); assertEquals(1,f.gmail.sends);
    }
    @Test void boundedRotationSkipsBlockedWorkAndSanitizesFailures() {
        var visited=new AtomicInteger();
        var worker=new PendingWorkScheduler(new ScheduledWorkStore(f.tx),f.jobs,f.clock,1,(s,id) -> {
            visited.incrementAndGet(); throw new IllegalStateException("provider secret");
        },null);
        for(int i=0;i<3;i++) { worker.tickWork(); assertEquals(1,worker.workStatus().visited()); assertEquals("WORK_FAILED",worker.workStatus().failure()); }
        assertEquals(3,visited.get()); worker.tickWork(); assertEquals(0,worker.workStatus().visited());
        assertEquals(0,f.gmail.sends);
    }
    @Test void restartDiscoversReadyAiAndPreparedReplyWithoutRegeneration() {
        var ai=new AiOrchestrationTest(); ai.setup();
        try {
            var input=ai.input("ready-for-scheduler");
            var chatbot=ai.worker(ai.valid(() -> {}), (s,id) -> false, point -> {});
            var worker=new PendingWorkScheduler(new ScheduledWorkStore(ai.f.tx),ai.f.jobs,ai.f.clock,20,
                    null,chatbot::processReply);
            worker.tickWork();
            assertEquals(1,ai.generations.get()); assertEquals("PREPARED",ai.f.jobs.inputs(ai.f.scope).getFirst().aiStatus());
            var restarted=new PendingWorkScheduler(new ScheduledWorkStore(ai.f.tx),ai.f.jobs,ai.f.clock,20,
                    ai.f.service()::dispatch,chatbot::processReply);
            restarted.tickWork(); restarted.tickWork();
            assertEquals(1,ai.generations.get()); assertEquals(1,ai.replies().size());
            assertEquals(Delivery.SENT,ai.replies().getFirst().state()); assertEquals(input.id(),ai.replies().getFirst().inboundId());
        } finally { ai.close(); }
    }
    @Test void expiredAiClaimBecomesFailedAndIsNotAutomaticallyRegenerated() {
        var ai=new AiOrchestrationTest(); ai.setup();
        try {
            var input=ai.input("interrupted-ai");
            ai.f.jobs.claimReply(ai.f.scope,input.id(),ai.f.clock.instant(),Duration.ofSeconds(1),"fake").orElseThrow();
            ai.f.clock.now=ai.f.clock.instant().plusSeconds(2);
            var chatbot=ai.worker(ai.valid(() -> {}));
            var worker=new PendingWorkScheduler(new ScheduledWorkStore(ai.f.tx),ai.f.jobs,ai.f.clock,20,
                    ai.f.service()::dispatch,chatbot::processReply);
            worker.tickWork(); ai.input("blocked-after-interruption"); worker.tickWork();
            assertEquals("FAILED",ai.f.jobs.inputs(ai.f.scope).getFirst().aiStatus());
            assertEquals(0,ai.generations.get()); assertEquals(0,worker.workStatus().visited());
        } finally { ai.close(); }
    }
    @Test void springWiringStartsExpiryWithoutProviderProfiles() throws Exception {
        f.clock.now=end();
        try(var context=new org.springframework.context.annotation.AnnotationConfigApplicationContext()) {
            context.getEnvironment().setActiveProfiles("mvp");
            context.registerBean(JpaUnitOfWork.class,() -> f.tx);
            context.registerBean(phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.class,() -> f.jobs);
            context.registerBean(Clock.class,() -> f.clock);
            context.register(phishing_simulation.com.phishing_simulation_system.backend.scheduling.SchedulingConfiguration.class);
            context.refresh();
            var worker=context.getBean(PendingWorkScheduler.class);
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
            while(worker.expiryStatus().lastTick()==null && System.nanoTime()<deadline) Thread.sleep(10);
            assertNotNull(worker.expiryStatus().lastTick()); assertNull(worker.expiryStatus().failure());
            assertEquals(CampaignStatus.COMPLETED,status()); assertEquals(0,f.gmail.sends);
        }
    }
    @Test void expiryContinuesWhileSchedulerAiLaneWaitsForProvider() throws Exception {
        var ai=new AiOrchestrationTest(); ai.setup();
        var entered=new CountDownLatch(1); var release=new CountDownLatch(1);
        try {
            ai.input("slow-provider");
            var chatbot=ai.worker(ai.valid(() -> { entered.countDown(); AiOrchestrationTest.await(release); }));
            var worker=new PendingWorkScheduler(new ScheduledWorkStore(ai.f.tx),ai.f.jobs,ai.f.clock,20,
                    ai.f.service()::dispatch,chatbot::processReply);
            try(var pool=Executors.newFixedThreadPool(2)) {
                var working=pool.submit(worker::tickWork); AiOrchestrationTest.await(entered);
                ai.f.clock.now=ai.f.orgs.read(ai.f.scope.organizationId(),s -> s.campaign(ai.f.scope.campaignId()).orElseThrow().getSchedule().getEndsAt());
                try {
                    pool.submit(worker::tickExpiry).get(10,TimeUnit.SECONDS);
                    assertEquals(SimulationOutcome.NO_RESPONSE,ai.f.result().getOutcome());
                } finally { release.countDown(); }
                working.get(10,TimeUnit.SECONDS);
                assertTrue(ai.replies().isEmpty()); assertEquals(1,ai.f.gmail.sends);
            }
        } finally { release.countDown(); ai.close(); }
    }
}
