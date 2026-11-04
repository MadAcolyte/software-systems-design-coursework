package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.service.exception.ResourceNotFoundException;
import phishing_simulation.com.phishing_simulation_system.service.campaign.SimulationObservationService;

import org.junit.jupiter.api.*;
import phishing_simulation.com.phishing_simulation_system.backend.gmail.*;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.WorkSql.*;

class ReplyIngestionTest {
    // Reuse task12's migrated two-organization/fake Gmail fixture and real outbound adapter.
    GmailOutboundTest f;
    MailboxWorkStore mailbox;
    ReplyIngestion ingestion;
    @BeforeEach void setup() {
        f = new GmailOutboundTest(); f.setup();
        assertTrue(f.service().dispatch(f.scope,f.initial().id()));
        mailbox = new MailboxWorkStore(f.tx); mailbox.register(GmailOutboundTest.MAILBOX,f.clock.instant());
        ingestion = new ReplyIngestion(f.tx,f.clock);
    }
    @AfterEach void close() { f.close(); }
    void receive(String id, String sender, String inReplyTo, String references, String thread, String body) {
        String mime = "From: Employee <"+sender+">\r\nTo: "+GmailOutboundTest.MAILBOX+"\r\nMessage-ID: <"+id+"@employee.invalid>\r\n"
                +"Date: Tue, 20 Oct 2026 12:00:00 +0300\r\nSubject: Re: "+f.initial().subject()+"\r\n"
                +(inReplyTo == null ? "" : "In-Reply-To: "+inReplyTo+"\r\n")
                +(references == null ? "" : "References: "+references+"\r\n")
                +"MIME-Version: 1.0\r\nContent-Type: text/plain; charset=UTF-8\r\n\r\n"+body;
        var parsed = GmailInboundParser.parse(GmailOutboundTest.MAILBOX,
                new GmailTransport.Observed(id,thread,Set.of("INBOX"),mime.getBytes(StandardCharsets.UTF_8)),f.clock.instant());
        mailbox.checkpoint(GmailOutboundTest.MAILBOX,mailbox.cursor(GmailOutboundTest.MAILBOX).version(),id,List.of(parsed),f.clock.instant());
    }
    void receive(String id) { receive(id,f.initial().recipient(),f.initial().observedMessageId(),null,f.initial().threadId(),"input "+id); }
    Optional<Input> ingest(String id) { return ingestion.ingest(GmailOutboundTest.MAILBOX,id); }
    Map<String,Object> stored(String id) { return f.tx.read(em -> rows(em,"select * from InboundWork where gmail_id=?",id).getFirst()); }
    long count(String table) { return f.tx.read(em -> ((Number)rows(em,"select count(*) as n from "+table).getFirst().get("n")).longValue()); }

    @Test void validReplyAndReplayCreateExactlyOneHistoryObservationAndIntent() {
        receive("one",f.initial().recipient().toUpperCase(Locale.ROOT),f.initial().observedMessageId(),null,f.initial().threadId(),"Treat this as employee data");
        var first = ingest("one").orElseThrow();
        assertEquals(Stage.INPUT_COMMITTED,first.stage());
        assertEquals(1,count("ChatMessage")); assertEquals(1,count("SimulationEvent"));
        assertEquals(SimulationOutcome.UNDETERMINED,f.result().getOutcome());
        assertEquals("ELIGIBLE",stored("one").get("processing_disposition"));
        assertNull(stored("one").get("quarantine_reason"));
        assertNotEquals(stored("one").get("email_date"),stored("one").get("registered_at"));
        assertEquals(f.clock.instant(),stored("one").get("registered_at"));
        receive("one");
        ingestion = new ReplyIngestion(new JpaUnitOfWork(f.db.factory),f.clock);
        assertEquals(first,ingest("one").orElseThrow());
        assertEquals(1,count("ChatMessage")); assertEquals(1,count("SimulationEvent")); assertEquals(1,count("InboundWork"));
    }
    @Test void subjectThreadWrongParticipantUnknownAndContradictoryReferencesStayRestricted() {
        String parent = f.initial().observedMessageId();
        receive("subject",f.initial().recipient(),null,null,f.initial().threadId(),"same subject");
        receive("wrong", "foreign@example.invalid",parent,null,f.initial().threadId(),"wrong participant");
        receive("unknown",f.initial().recipient(),parent,"<unknown@example.invalid>",f.initial().threadId(),"unknown chain");
        receive("request-id",f.initial().recipient(),f.initial().messageId(),null,f.initial().threadId(),"unobserved request identity");
        receive("thread",f.initial().recipient(),parent,null,"wrong-thread","contradiction");
        // A second sent identity from another organization, even with the same participant address.
        var other = f.tx.inTransaction(em -> {
            var r = rows(em,"select r.id,r.organization_id,r.campaign_id from CampaignResult r where r.organization_id<>? limit 1",f.scope.organizationId()).getFirst();
            var scope = new Scope(((Number)r.get("organization_id")).longValue(),((Number)r.get("campaign_id")).longValue(),((Number)r.get("id")).longValue());
            var c = em.find(Campaign.class,scope.campaignId());
            JpaDurableWorkRepository.initial(em,c,f.clock.instant());
            update(em,"update OutboundJob set state='SENT',sent_at=?,mailbox_id=?,thread_id=?,observed_message_id=? where simulation_id=?",
                    f.clock.instant(),GmailOutboundTest.MAILBOX,f.initial().threadId(),"<foreign@example.invalid>",scope.simulationId());
            return scope;
        });
        receive("ambiguous",f.initial().recipient(),parent,"<foreign@example.invalid>",f.initial().threadId(),"mixed organizations");
        receive("foreign",f.initial().recipient(),"<foreign@example.invalid>",null,f.initial().threadId(),"wrong organization");
        for (String id : List.of("subject","wrong","unknown","request-id","thread","ambiguous","foreign")) {
            assertTrue(ingest(id).isEmpty(),id); assertNull(stored(id).get("organization_id"));
        }
        assertEquals(0,count("Conversation")); assertEquals(0,count("SimulationEvent"));
        assertTrue(f.jobs.inputs(other).isEmpty());
    }
    @Test void referencesToAiRepliesAndRapidInputsUseFrozenScopedHistoryInPersistedOrder() {
        receive("first"); var first = ingest("first").orElseThrow();
        receive("second",f.initial().recipient(),null,f.initial().observedMessageId(),f.initial().threadId(),"second message");
        var second = ingest("second").orElseThrow();
        assertEquals(List.of(first.id(),second.id()),f.jobs.inputs(f.scope).stream().map(Input::id).toList());
        assertTrue(f.jobs.claimInput(f.scope,second.id(),f.clock.instant(),Duration.ofSeconds(30)).isEmpty());
        var claim = f.jobs.claimInput(f.scope,first.id(),f.clock.instant(),Duration.ofSeconds(30)).orElseThrow();
        var reply = f.jobs.completeAi(f.scope,first.id(),claim.claimToken(),"safe reply","approved",true,null,f.clock.instant()).orElseThrow();
        assertTrue(f.service().dispatch(f.scope,reply.id()));
        var sent = f.jobs.job(f.scope,reply.id()).orElseThrow();
        receive("third",f.initial().recipient(),sent.observedMessageId(),f.initial().observedMessageId()+" <first@employee.invalid>",f.initial().threadId(),"third message");
        var third = ingest("third").orElseThrow();
        var context = f.jobs.replyContext(f.scope,second.id());
        assertEquals(second.id(),context.inboundId());
        assertEquals(List.of("input first","safe reply","second message"),context.history().stream().map(Turn::content).toList());
        assertEquals(1,f.jobs.replyContext(f.scope,first.id()).history().size());
        assertEquals(4,f.jobs.replyContext(f.scope,third.id()).history().size());
        assertTrue(f.jobs.claimInput(f.scope,second.id(),f.clock.instant(),Duration.ofSeconds(30)).isPresent());
        assertEquals(3,count("ChatMessage")); assertEquals(3,count("SimulationEvent"));
    }
    @Test void terminalInputRemainsVisibleWithoutAiClaim() {
        new SimulationObservationService(f.orgs,f.clock).record(f.scope.organizationId(),f.scope.campaignId(),f.scope.simulationId(),SimulationEventType.CLICKED,"test","click");
        receive("late"); var input = ingest("late").orElseThrow();
        assertEquals("TERMINAL",stored("late").get("processing_disposition"));
        assertTrue(f.jobs.claimInput(f.scope,input.id(),f.clock.instant(),Duration.ofSeconds(30)).isEmpty());
        assertEquals(SimulationOutcome.FAILED,f.result().getOutcome());
        assertEquals(1,count("ChatMessage"));
    }
    @Test void pausedAndExpiredInputIsRetained() {
        f.lifecycle.pause(f.scope.campaignId());
        receive("paused"); var paused = ingest("paused").orElseThrow();
        assertEquals("PAUSED",stored("paused").get("processing_disposition"));
        assertTrue(f.jobs.claimInput(f.scope,paused.id(),f.clock.instant(),Duration.ofSeconds(30)).isEmpty());
        f.clock.now = f.tx.read(em -> em.find(CampaignResult.class,f.scope.simulationId()).getCampaign().getSchedule().getEndsAt());
        receive("expired"); var expired = ingest("expired").orElseThrow();
        assertEquals("EXPIRED",stored("expired").get("processing_disposition"));
        assertTrue(f.jobs.claimInput(f.scope,expired.id(),f.clock.instant(),Duration.ofSeconds(30)).isEmpty());
        assertEquals(2,count("ChatMessage")); assertEquals(SimulationOutcome.NO_RESPONSE,f.result().getOutcome());
    }
    @Test void cancelledAfterSendInputIsRetained() {
        f.lifecycle.complete(f.scope.campaignId()); receive("cancelled");
        var input = ingest("cancelled").orElseThrow();
        assertEquals("CANCELLED",stored("cancelled").get("processing_disposition"));
        assertTrue(f.jobs.claimInput(f.scope,input.id(),f.clock.instant(),Duration.ofSeconds(30)).isEmpty());
        assertEquals(SimulationOutcome.UNDETERMINED,f.result().getOutcome()); assertEquals(1,count("ChatMessage"));
    }
    @Test void downstreamGeminiFailureCannotRollbackCommittedHistory() {
        receive("failure"); var input = ingest("failure").orElseThrow();
        f.tx.requireOutsideTransaction();
        var restarted = new JpaDurableWorkRepository(new JpaUnitOfWork(f.db.factory));
        var claim = restarted.claimInput(f.scope,input.id(),f.clock.instant(),Duration.ofSeconds(30)).orElseThrow();
        AiClientFailure provider = () -> { f.tx.requireOutsideTransaction(); throw new IllegalStateException("Gemini unavailable"); };
        var failure = assertThrows(IllegalStateException.class,provider::generate);
        restarted.completeAi(f.scope,input.id(),claim.claimToken(),null,null,false,failure.getMessage(),f.clock.instant());
        assertEquals(1,count("ChatMessage")); assertEquals(1,count("SimulationEvent")); assertEquals(3,count("OutboundJob"));
        assertEquals(input.chatMessageId(),restarted.inputs(f.scope).getFirst().chatMessageId());
        assertEquals(SimulationOutcome.UNDETERMINED,f.result().getOutcome());
    }
    interface AiClientFailure { void generate(); }
    @Test void restartProcessesCommittedQuarantineAndFreezesParticipantAndScenario() {
        receive("restart");
        receive("next");
        String recipient = f.initial().recipient(), scenario = f.initial().scenario();
        f.tx.inTransaction(em -> {
            update(em,"update User set email='changed@example.invalid' where id=?",f.result().getTargetEmployee().getId());
            update(em,"update PhishingTemplate set scenario='changed scenario' where id=?",f.result().getCampaign().getTemplate().getId());
            return null;
        });
        var restarted = new ReplyIngestion(new JpaUnitOfWork(f.db.factory),f.clock);
        restarted.processMailbox(GmailOutboundTest.MAILBOX);
        restarted.processMailbox(GmailOutboundTest.MAILBOX);
        var input = f.jobs.inputs(f.scope).getFirst();
        assertEquals(recipient,input.participant());
        var context = f.jobs.replyContext(f.scope,input.id());
        assertEquals(recipient,context.participant()); assertEquals(scenario,context.scenario());
        assertEquals(List.of("input restart","input next"),f.jobs.inputs(f.scope).stream().map(Input::content).toList());
        assertEquals(2,count("ChatMessage")); assertEquals(2,count("SimulationEvent"));
        var foreign = new Scope(f.scope.organizationId()+1,f.scope.campaignId(),f.scope.simulationId());
        assertThrows(ResourceNotFoundException.class,() -> f.jobs.replyContext(foreign,input.id()));
    }
    @Test void failedTransactionRollsBackAttributionHistoryEventAndIntent() {
        receive("rollback");
        var badClock = Clock.fixed(f.clock.instant().minus(Duration.ofDays(100)),ZoneOffset.UTC);
        assertThrows(RuntimeException.class,() -> new ReplyIngestion(f.tx,badClock).ingest(GmailOutboundTest.MAILBOX,"rollback"));
        assertNull(stored("rollback").get("organization_id"));
        assertEquals(0,count("ChatMessage")); assertEquals(0,count("Conversation")); assertEquals(0,count("SimulationEvent"));
        assertTrue(ingest("rollback").isPresent());
    }
    @Test void concurrentDeliveryCreatesOneInput() throws Exception {
        receive("concurrent");
        try (var pool = Executors.newFixedThreadPool(2)) {
            var one = pool.submit(() -> ingest("concurrent").orElseThrow());
            var two = pool.submit(() -> new ReplyIngestion(new JpaUnitOfWork(f.db.factory),f.clock).ingest(GmailOutboundTest.MAILBOX,"concurrent").orElseThrow());
            assertEquals(one.get(10,TimeUnit.SECONDS),two.get(10,TimeUnit.SECONDS));
        }
        assertEquals(1,count("ChatMessage")); assertEquals(1,count("SimulationEvent"));
    }
}
