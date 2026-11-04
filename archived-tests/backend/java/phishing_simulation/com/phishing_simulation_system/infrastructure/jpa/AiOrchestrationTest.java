package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.service.messaging.ChatbotService;
import phishing_simulation.com.phishing_simulation_system.service.exception.ResourceNotFoundException;
import phishing_simulation.com.phishing_simulation_system.service.campaign.SimulationObservationService;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import phishing_simulation.com.phishing_simulation_system.ai.*;
import phishing_simulation.com.phishing_simulation_system.backend.gmail.OutgoingMime;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import static org.junit.jupiter.api.Assertions.*;

class AiOrchestrationTest {
    ReplyIngestionTest ingestion;
    GmailOutboundTest f;
    AtomicInteger generations;
    List<AiRequest> requests;
    @BeforeEach void setup() {
        ingestion = new ReplyIngestionTest(); ingestion.setup(); f = ingestion.f;
        generations = new AtomicInteger(); requests = new CopyOnWriteArrayList<>();
    }
    @AfterEach void close() { ingestion.close(); }
    Input input(String id) { ingestion.receive(id); return ingestion.ingest(id).orElseThrow(); }
    AiClient valid(Runnable during) {
        return new ValidatedAiClient(request -> {
            f.tx.requireOutsideTransaction(); generations.incrementAndGet(); requests.add(request); during.run();
            return "Please review {{TRAINING_LINK}}";
        },(request,candidate) -> { f.tx.requireOutsideTransaction(); return new AiReviewer.Review(true,true,true,"APPROVED"); },"fake-model",f.clock);
    }
    ChatbotService worker(AiClient client) { return worker(client,f.service()::dispatch,point -> {}); }
    ChatbotService worker(AiClient client, ChatbotService.ReplyDispatch dispatch, Consumer<ChatbotService.CrashPoint> crash) {
        // Reconstructed persistence adapter models a restarted worker using the same database.
        var tx = new JpaUnitOfWork(f.db.factory);
        return new ChatbotService(client,f.clock,new JpaDurableWorkRepository(tx),dispatch,tx::requireOutsideTransaction,crash);
    }
    boolean run(ChatbotService worker, Input input) { return worker.processReply(f.scope,input.id()); }
    List<Job> replies() { return f.jobs.jobs(f.scope).stream().filter(j -> j.inboundId() != null).toList(); }
    List<String> states() { return f.jobs.technicalEvents(f.scope).stream().map(TechnicalEvent::state).toList(); }
    @Test void demoProfileFaultPersistsInputAndRestoringAdapterAllowsExplicitRetry() {
        var in = input("demo-fault");
        try (var context = new org.springframework.context.annotation.AnnotationConfigApplicationContext()) {
            context.getEnvironment().setActiveProfiles("mvp", "gemini", "demo-ai-fault");
            context.getEnvironment().getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource(
                    "demo", Map.of("MVP_DEMO_AI_FAULT_RESULT_ID", Long.toString(f.scope.simulationId()))));
            context.registerBean("aiClient", AiClient.class, () -> valid(() -> {}));
            context.registerBean(Clock.class, () -> f.clock);
            context.register(phishing_simulation.com.phishing_simulation_system.backend.gemini.DemoAiFaultConfiguration.class);
            context.refresh();
            var sentAt = f.result().getSentAt();
            assertFalse(run(worker(context.getBean(AiClient.class)), in));
            assertEquals(1, ingestion.count("ChatMessage"));
            assertEquals(0, generations.get());
            assertEquals(1, f.gmail.sends); // Initial send only.
            assertTrue(replies().isEmpty());
            assertEquals(sentAt, f.result().getSentAt());
            assertEquals(SimulationOutcome.UNDETERMINED, f.result().getOutcome());
            var evidence = f.jobs.attempts(f.scope).getFirst().evidence();
            assertEquals("demo-controlled-fault", evidence.model());
            assertEquals(ProviderFailure.Kind.UNAVAILABLE, evidence.failure());
        }
        // A reconstructed normal worker does not automatically retry failed input.
        assertFalse(run(worker(valid(() -> {})), in));
        new WorkRecoveryStore(f.tx).retry(f.actor, f.scope.simulationId(), in.id(), true,
                "Demo profile removed", f.clock.instant());
        assertTrue(run(worker(valid(() -> {})), in));
        assertEquals(1, ingestion.count("ChatMessage"));
        assertEquals(1, generations.get());
        assertEquals(2, f.gmail.sends);
        assertEquals(Delivery.SENT, replies().getFirst().state());
        assertEquals(SimulationOutcome.UNDETERMINED, f.result().getOutcome());
    }
    @Test void analystRetryReusesInputAndCreatesOnlyOneGenerationAndReply() {
        var in=input("retry");
        assertFalse(run(worker(request -> { throw new IllegalStateException("unavailable"); }),in));
        var recovery=new WorkRecoveryStore(f.tx);
        var queued=recovery.retry(f.actor,f.scope.simulationId(),in.id(),true,"Provider restored",f.clock.instant());
        assertEquals("QUEUED",queued.result());
        assertThrows(IllegalStateException.class,() -> recovery.retry(f.actor,f.scope.simulationId(),in.id(),true,"duplicate",f.clock.instant()));
        assertTrue(run(worker(valid(() -> {})),in));
        assertEquals(1,ingestion.count("ChatMessage")); assertEquals(1,replies().size());
        assertEquals(2,f.jobs.attempts(f.scope).size()); assertEquals(1,generations.get());
        assertEquals(SimulationOutcome.UNDETERMINED,f.result().getOutcome());
    }
    @Test void replyWorkerRacesAnalystRetryWithoutDuplicateInputCandidateOrSend() throws Exception {
        var in=input("retry-race");
        assertFalse(run(worker(request -> { throw new IllegalStateException("offline"); }),in));
        var go=new CountDownLatch(1);
        try (var pool=Executors.newFixedThreadPool(2)) {
            var retry=pool.submit(() -> {
                await(go);
                return new WorkRecoveryStore(new JpaUnitOfWork(f.db.factory)).retry(f.actor,f.scope.simulationId(),in.id(),true,"Restored",f.clock.instant());
            });
            var processing=pool.submit(() -> { await(go); return run(worker(valid(() -> {})),in); });
            go.countDown(); assertEquals("QUEUED",retry.get(10,TimeUnit.SECONDS).result());
            processing.get(10,TimeUnit.SECONDS);
        }
        // If the worker saw FAILED before the retry committed, the next tick performs the work.
        run(worker(valid(() -> {})),in);
        assertFalse(run(worker(valid(() -> {})),in));
        assertEquals(1,generations.get()); assertEquals(1,ingestion.count("ChatMessage"));
        assertEquals(1,replies().size()); assertEquals(Delivery.SENT,replies().getFirst().state());
        assertEquals(2,f.gmail.sends); assertEquals(2,f.jobs.attempts(f.scope).size());
        assertEquals(SimulationOutcome.UNDETERMINED,f.result().getOutcome());
    }
    static void await(CountDownLatch latch) {
        try { assertTrue(latch.await(10,TimeUnit.SECONDS)); } catch (InterruptedException e) { throw new AssertionError(e); }
    }
    @Test void normalAndRestartProduceOneValidatedCandidateAndConfirmedReply() {
        var in = input("normal");
        assertTrue(run(worker(valid(() -> {})),in));
        assertFalse(run(worker(valid(() -> {})),in));
        assertEquals(1,generations.get()); assertEquals(1,replies().size());
        assertEquals(1,ingestion.count("ChatMessage"));
        assertEquals(2,f.gmail.sends);
        var attempt = f.jobs.attempts(f.scope).getFirst().evidence();
        assertTrue(attempt.accepted()); assertEquals("fake-model",attempt.model());
        assertEquals(f.clock.instant(),attempt.reviewStartedAt());
        assertEquals(attempt.normalizedCandidate(),replies().getFirst().body());
        assertEquals(Delivery.SENT,replies().getFirst().state());
        assertEquals(SimulationOutcome.UNDETERMINED,f.result().getOutcome());
        assertTrue(states().containsAll(List.of("AI_GENERATED","PREPARED","DELIVERY_SENDING","DELIVERY_SENT")));
        var events = f.jobs.technicalEvents(f.scope);
        assertEquals(events.size(),events.stream().map(TechnicalEvent::sequence).distinct().count());
    }
    @Test void twoRapidInputsAndDuplicateWorkersSerializeInPersistedOrder() throws Exception {
        var first = input("first"); var second = input("second");
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var running = pool.submit(() -> run(worker(valid(() -> { entered.countDown(); await(release); })),first));
            await(entered);
            try {
                assertFalse(run(worker(valid(() -> {})),first));
                assertFalse(run(worker(valid(() -> {})),second));
            } finally { release.countDown(); }
            assertTrue(running.get(10,TimeUnit.SECONDS));
        }
        assertTrue(run(worker(valid(() -> {})),second));
        assertEquals(2,generations.get()); assertEquals(2,replies().size());
        assertEquals(1,requests.getFirst().messages().size());
        assertEquals(List.of(true,false,true),requests.getLast().messages().stream().map(AiRequest.Message::employee).toList());
    }
    @ParameterizedTest @ValueSource(strings={"timeout","invalid","semantic","review-timeout","unexpected"})
    void failuresPreserveInputEvidenceAndOutcomeAndNeverAutomaticallyRetry(String failure) {
        var in = input("failure");
        AiClient client = failure.equals("unexpected") ? request -> { generations.incrementAndGet(); throw new IllegalStateException("secret"); }
            : new ValidatedAiClient(request -> {
                generations.incrementAndGet();
                if (failure.equals("timeout")) throw new ProviderFailure(ProviderFailure.Kind.TIMEOUT);
                return failure.equals("invalid") ? "<b>invalid</b>" : "Please review {{TRAINING_LINK}}";
            },(request,candidate) -> {
                if (failure.equals("review-timeout")) throw new ProviderFailure(ProviderFailure.Kind.TIMEOUT);
                return new AiReviewer.Review(false,true,true,"REJECTED");
            },"fake-model",f.clock);
        assertFalse(run(worker(client),in)); assertFalse(run(worker(client),in));
        var second = input("later"); assertFalse(run(worker(valid(() -> {})),second));
        assertEquals(1,generations.get()); assertTrue(replies().isEmpty());
        assertEquals(2,ingestion.count("ChatMessage"));
        assertEquals(SimulationOutcome.UNDETERMINED,f.result().getOutcome());
        assertEquals("FAILED",f.jobs.inputs(f.scope).getFirst().aiStatus());
        assertEquals(1,f.jobs.attempts(f.scope).size());
        var evidence = f.jobs.attempts(f.scope).getFirst().evidence();
        assertFalse(evidence.accepted()); assertNotEquals("secret",evidence.safeReason());
        assertTrue(states().contains("FAILED"));
        assertTrue(states().contains(failure.equals("invalid") || failure.equals("semantic") ? "AI_REJECTED" : "AI_FAILED"));
    }
    @ParameterizedTest @ValueSource(strings={"click","report","expiry","complete"})
    void terminalOrExpiryWhileProviderIsBlockedSuppressesAcceptedContent(String terminal) throws Exception {
        var in = input("race");
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        try (var pool = Executors.newSingleThreadExecutor()) {
            var running = pool.submit(() -> run(worker(valid(() -> { entered.countDown(); await(release); })),in));
            await(entered);
            try {
                if (terminal.equals("expiry")) f.clock.now = f.tx.read(em -> em.find(CampaignResult.class,f.scope.simulationId()).getCampaign().getSchedule().getEndsAt());
                else if (terminal.equals("complete")) f.lifecycle.complete(f.scope.campaignId());
                else new SimulationObservationService(f.orgs,f.clock).record(f.scope.organizationId(),f.scope.campaignId(),f.scope.simulationId(),
                        terminal.equals("click") ? SimulationEventType.CLICKED : SimulationEventType.REPORTED,"test",terminal);
            } finally { release.countDown(); }
            assertFalse(running.get(10,TimeUnit.SECONDS));
        }
        assertTrue(replies().isEmpty()); assertEquals(1,ingestion.count("ChatMessage"));
        assertTrue(f.jobs.attempts(f.scope).getFirst().evidence().accepted());
        assertTrue(states().contains("SUPPRESSED"));
        assertEquals(terminal.equals("complete") ? SimulationOutcome.UNDETERMINED : terminal.equals("expiry") ? SimulationOutcome.NO_RESPONSE : terminal.equals("click") ? SimulationOutcome.FAILED : SimulationOutcome.SUCCESSFUL_DETECTION,f.result().getOutcome());
        if (terminal.equals("complete")) assertEquals(SimulationState.CANCELLED,f.result().getState());
        assertFalse(run(worker(valid(() -> {})),in)); assertEquals(1,generations.get());
    }
    @Test void pauseDuringGenerationRetainsCandidateUntilResume() {
        var in = input("pause");
        assertFalse(run(worker(valid(() -> f.lifecycle.pause(f.scope.campaignId()))),in));
        assertEquals(Delivery.PENDING,replies().getFirst().state());
        f.lifecycle.resume(f.scope.campaignId());
        assertTrue(run(worker(valid(() -> {})),in)); assertEquals(1,generations.get());
    }
    @Test void confirmedFifthBlocksSixthGenerationAndSend() {
        for (int n=1;n<=5;n++) assertTrue(run(worker(valid(() -> {})),input("reply-"+n)));
        var sixth = input("sixth");
        assertFalse(run(worker(valid(() -> {})),sixth));
        assertEquals(5,generations.get()); assertEquals(5,f.jobs.sentAiReplyCount(f.scope));
        assertEquals(6,f.gmail.sends); assertTrue(states().contains("SUPPRESSED"));
    }
    @Test void concurrentFifthAndUncertainAcceptanceBlockSixthUntilReconciliation() throws Exception {
        for (int n=1;n<=4;n++) assertTrue(run(worker(valid(() -> {})),input("reply-"+n)));
        var fifth = input("fifth"); var sixth = input("sixth");
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        try (var pool = Executors.newSingleThreadExecutor()) {
            var running = pool.submit(() -> run(worker(valid(() -> { entered.countDown(); await(release); })),fifth));
            await(entered);
            try { assertFalse(run(worker(valid(() -> {})),sixth)); f.gmail.disconnect=true; }
            finally { release.countDown(); }
            assertFalse(running.get(10,TimeUnit.SECONDS));
        }
        f.gmail.disconnect=false;
        assertFalse(run(worker(valid(() -> {})),fifth)); assertFalse(run(worker(valid(() -> {})),sixth));
        assertEquals(5,generations.get()); assertEquals(4,f.jobs.sentAiReplyCount(f.scope));
        assertEquals(1,replies().stream().filter(j -> j.state()==Delivery.UNCERTAIN).count());
        assertEquals(6,f.gmail.sends);
    }
    static class Crash extends Error {}
    @ParameterizedTest @EnumSource(ChatbotService.CrashPoint.class)
    void crashesNeverRegenerateCommittedCandidatesOrAutomaticallyRetryInterruptedWork(ChatbotService.CrashPoint point) {
        var in = input("crash");
        assertThrows(Crash.class,() -> run(worker(valid(() -> {}),f.service()::dispatch,p -> { if (p==point) throw new Crash(); }),in));
        int calls = generations.get();
        if (point == ChatbotService.CrashPoint.AFTER_CANDIDATE_COMMIT) {
            assertTrue(run(worker(valid(() -> {})),in)); assertEquals(1,replies().size());
        } else {
            f.clock.now=f.clock.now.plusSeconds(300); f.jobs.recover(f.scope,f.clock.instant());
            assertFalse(run(worker(valid(() -> {})),in));
            assertTrue(states().contains("AI_INTERRUPTED")); assertEquals(1,f.jobs.attempts(f.scope).size());
            var evidence = f.jobs.attempts(f.scope).getFirst().evidence();
            assertEquals("fake-model",evidence.model());
            assertEquals(ProviderFailure.Kind.INTERRUPTED,evidence.failure());
            assertTrue(evidence.recoverable());
        }
        assertEquals(calls,generations.get()); assertEquals(1,ingestion.count("ChatMessage"));
    }
    @ParameterizedTest @EnumSource(DurableDispatcher.CrashPoint.class)
    void sendCrashesReserveDeliveryAndNeverResend(DurableDispatcher.CrashPoint point) {
        var in = input("send-crash");
        ChatbotService.ReplyDispatch dispatch = (scope,id) -> {
            var job=f.jobs.job(scope,id).orElseThrow();
            var rendered=new OutgoingMime("http://localhost:8080").render(job,f.jobs.mailContext(scope,id),GmailOutboundTest.MAILBOX);
            f.jobs.prepareMail(scope,id,rendered.subject(),rendered.body(),rendered.request(),f.clock.instant());
            return new DurableDispatcher(f.tx,f.jobs,f.clock,p -> { if(p==point) throw new Crash(); })
                    .dispatchMail(scope,id,new phishing_simulation.com.phishing_simulation_system.backend.gmail.GmailApiSender(f.gmail));
        };
        assertThrows(Crash.class,() -> run(worker(valid(() -> {}),dispatch,p -> {}),in));
        f.clock.now=f.clock.now.plusSeconds(120); f.jobs.recover(f.scope,f.clock.instant());
        assertFalse(run(worker(valid(() -> {})),in));
        assertEquals(1,generations.get()); assertEquals(1,replies().size());
        assertEquals(point == DurableDispatcher.CrashPoint.AFTER_CONFIRM ? Delivery.SENT : Delivery.UNCERTAIN,replies().getFirst().state());
        assertEquals(point == DurableDispatcher.CrashPoint.AFTER_CLAIM ? 1 : 2,f.gmail.sends);
    }
    @Test void terminalBetweenCandidateCommitAndDispatchRecordsSuppression() {
        var in=input("prepared");
        assertThrows(Crash.class,() -> run(worker(valid(() -> {}),f.service()::dispatch,p -> {
            if(p==ChatbotService.CrashPoint.AFTER_CANDIDATE_COMMIT) throw new Crash();
        }),in));
        new SimulationObservationService(f.orgs,f.clock).record(f.scope.organizationId(),f.scope.campaignId(),f.scope.simulationId(),SimulationEventType.CLICKED,"test","click");
        assertFalse(run(worker(valid(() -> {})),in));
        assertEquals(Delivery.FAILED,replies().getFirst().state()); assertTrue(states().contains("SUPPRESSED"));
        assertEquals(1,generations.get()); assertEquals(1,f.gmail.sends);
    }
    @Test void missingOptionalInboundThreadUsesConfirmedInitialThread() {
        ingestion.receive("missing-thread",f.initial().recipient(),f.initial().observedMessageId(),null,null,"Employee question");
        var in=ingestion.ingest("missing-thread").orElseThrow();
        assertTrue(run(worker(valid(() -> {})),in));
        assertEquals(f.initial().threadId(),replies().getFirst().threadId());
        assertEquals(1,generations.get());
    }
    @Test void legacyCompletedAttemptsAreNotMislabeledAsInterrupted() {
        var in=input("legacy");
        var claim=f.jobs.claimInput(f.scope,in.id(),f.clock.instant(),Duration.ofSeconds(30)).orElseThrow();
        f.jobs.completeAi(f.scope,in.id(),claim.claimToken(),"Please review {{TRAINING_LINK}}","APPROVED",true,null,f.clock.instant());
        assertEquals("LEGACY_ACCEPTED",f.jobs.attempts(f.scope).getFirst().status());
        assertTrue(run(worker(valid(() -> {})),in));
        assertEquals(0,generations.get());
    }
    @Test void expiryBeforeGenerationIsSuppressedWithoutCallingProvider() {
        var in=input("expired-before-claim");
        f.clock.now=f.tx.read(em -> em.find(CampaignResult.class,f.scope.simulationId()).getCampaign().getSchedule().getEndsAt());
        assertFalse(run(worker(valid(() -> {})),in));
        assertTrue(f.jobs.attempts(f.scope).isEmpty()); assertEquals(0,generations.get());
        assertEquals(SimulationOutcome.NO_RESPONSE,f.result().getOutcome());
        assertTrue(states().contains("SUPPRESSED"));
    }
    @Test void enclosingTransactionIsRejectedBeforeAnyProviderOrClaim() {
        var in=input("transaction");
        var worker=new ChatbotService(valid(() -> {}),f.clock,f.jobs,f.service()::dispatch,f.tx::requireOutsideTransaction,p -> {});
        assertThrows(IllegalStateException.class,() -> f.tx.inTransaction(em -> worker.processReply(f.scope,in.id())));
        assertEquals(0,generations.get()); assertTrue(f.jobs.attempts(f.scope).isEmpty());
    }
    @Test void foreignParentScopeCannotReadOrProcessEvidence() {
        var in=input("scoped"); assertTrue(run(worker(valid(() -> {})),in));
        var b=f.tx.read(em -> {
            var campaign=em.createQuery("from Campaign where organization.code='b'",Campaign.class).getSingleResult();
            return new Scope(campaign.getOrganization().getId(),campaign.getId(),campaign.getTargets().getFirst().getId());
        });
        var before=phishing_simulation.com.phishing_simulation_system.support.TwoOrganizationFixture.snapshot(f.db.factory);
        int sends=f.gmail.sends;
        for (var foreign:List.of(new Scope(b.organizationId(),f.scope.campaignId(),f.scope.simulationId()),
                new Scope(f.scope.organizationId(),b.campaignId(),f.scope.simulationId()),
                new Scope(f.scope.organizationId(),f.scope.campaignId(),b.simulationId()))) {
            assertThrows(ResourceNotFoundException.class,() -> worker(valid(() -> {})).processReply(foreign,in.id()));
            assertThrows(ResourceNotFoundException.class,() -> f.jobs.attempts(foreign));
            assertThrows(ResourceNotFoundException.class,() -> f.jobs.technicalEvents(foreign));
            assertThrows(ResourceNotFoundException.class,() -> f.jobs.recover(foreign,f.clock.instant()));
            assertThrows(ResourceNotFoundException.class,() -> f.service().dispatch(foreign,replies().getFirst().id()));
            assertEquals(before,phishing_simulation.com.phishing_simulation_system.support.TwoOrganizationFixture.snapshot(f.db.factory));
        }
        assertEquals(sends,f.gmail.sends); assertEquals(1,generations.get());
    }
}
