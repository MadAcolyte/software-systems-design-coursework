package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext;
import phishing_simulation.com.phishing_simulation_system.service.exception.ResourceNotFoundException;
import phishing_simulation.com.phishing_simulation_system.service.campaign.SimulationObservationService;

import org.junit.jupiter.api.*;
import phishing_simulation.com.phishing_simulation_system.backend.gmail.*;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.WorkSql.*;

class ReportIngestionTest {
    static final String REPORTER="reports@example.invalid";
    GmailOutboundTest f;
    MailboxWorkStore mailbox;
    ReportIngestion reports;
    @BeforeEach void setup() {
        f=new GmailOutboundTest(); f.setup(); assertTrue(f.service().dispatch(f.scope,f.initial().id()));
        mailbox=new MailboxWorkStore(f.tx); mailbox.register(REPORTER,f.clock.instant());
        reports=new ReportIngestion(f.tx,f.clock,ReportMime.DEFAULT_LIMITS);
    }
    @AfterEach void close() { f.close(); }
    static String mime(String sender,String embedded) {
        return "From: "+sender+"\r\nTo: "+REPORTER+"\r\nMessage-ID: <report@employee.invalid>\r\n"
                +"Date: Tue, 20 Oct 2026 12:00:00 +0300\r\nSubject: Forged arbitrary subject\r\n"
                +"MIME-Version: 1.0\r\nContent-Type: multipart/mixed; boundary=outer\r\n\r\n"
                +"--outer\r\nContent-Type: text/plain\r\n\r\nReport\r\n"
                +"--outer\r\nContent-Type: message/rfc822\r\nContent-Disposition: attachment; filename=original.eml\r\n\r\n"
                +embedded+"\r\n--outer--\r\n";
    }
    static String embedded(String id) {
        return (id==null?"":"Message-ID: "+id+"\r\n")+"From: sender@example.invalid\r\nContent-Type: text/plain\r\n\r\nOriginal content";
    }
    void receive(String id,String raw) {
        receive(REPORTER,id,raw);
    }
    void receive(String address,String id,String raw) {
        mailbox.register(address,f.clock.instant());
        var parsed=GmailInboundParser.parse(address,new GmailTransport.Observed(id,"unrelated-report-thread",Set.of("INBOX"),raw.getBytes(StandardCharsets.UTF_8)),f.clock.instant());
        mailbox.checkpoint(address,mailbox.cursor(address).version(),id,List.of(parsed),f.clock.instant());
    }
    void valid(String id,String messageId) { receive(id,mime(f.initial().recipient(),embedded(messageId))); }
    Map<String,Object> decision(String id) {
        return f.tx.read(em -> rows(em,"select d.* from ReportDecision d join InboundWork i on i.id=d.inbound_id where i.gmail_id=?",id).getFirst());
    }
    long count(String table) { return f.tx.read(em -> ((Number)rows(em,"select count(*) as n from "+table).getFirst().get("n")).longValue()); }
    @Test void initialReportAndRestartReplayProduceOneDecisionAndOutcome() {
        valid("initial",f.initial().observedMessageId());
        reports.processMailbox(REPORTER);
        assertEquals(SimulationOutcome.SUCCESSFUL_DETECTION,f.result().getOutcome());
        assertEquals("FIRST_ACTION",decision("initial").get("reason"));
        assertEquals(f.clock.instant(),decision("initial").get("registered_at"));
        new ReportIngestion(new JpaUnitOfWork(f.db.factory),f.clock,ReportMime.DEFAULT_LIMITS).processMailbox(REPORTER);
        reports.ingest(REPORTER,"initial");
        assertEquals(1,count("ReportDecision")); assertEquals(1,count("SimulationEvent"));
        assertEquals(0,count("ChatMessage"));
        var review=new ReportReviewStore(f.tx).list(f.actor,f.scope.campaignId());
        assertEquals(1,review.size()); assertEquals(f.initial().id(),review.getFirst().outboundId());
    }
    @Test void confirmedAiReplyCanBeReported() {
        var job=f.reply("employee","safe response"); assertTrue(f.service().dispatch(f.scope,job.id()));
        var sent=f.jobs.job(f.scope,job.id()).orElseThrow();
        valid("reply",sent.observedMessageId()); reports.processMailbox(REPORTER);
        assertEquals(SimulationOutcome.SUCCESSFUL_DETECTION,f.result().getOutcome());
        assertEquals(sent.id(),decision("reply").get("outbound_id"));
    }
    @Test void rejectedReportsRemainUnassignedAndCannotAwardSuccess() {
        receive("wrong",mime("stranger@example.invalid",embedded(f.initial().observedMessageId())));
        valid("unknown","<unknown@example.invalid>"); valid("request",f.initial().messageId());
        receive("missing",mime(f.initial().recipient(),embedded(null)));
        receive("duplicate",mime(f.initial().recipient(),"Message-ID: <one@invalid>\r\n"+embedded("<two@invalid>")));
        receive("malformed",mime(f.initial().recipient(),embedded(f.initial().observedMessageId())).replace("--outer--","--broken--"));
        receive("subject","From: "+f.initial().recipient()+"\r\nMessage-ID: <outer@invalid>\r\nSubject: "+f.initial().subject()+"\r\n\r\n"+f.result().getTrackingToken());
        var before=f.tx.read(em -> rows(em,"select * from CampaignResult where organization_id<>?",f.scope.organizationId()));
        reports.processMailbox(REPORTER);
        assertEquals(7,count("ReportDecision")); assertEquals(0,count("SimulationEvent"));
        assertEquals("WRONG_REPORTER",decision("wrong").get("reason"));
        assertEquals("MISSING_ID",decision("missing").get("reason"));
        assertEquals("DUPLICATE_ID",decision("duplicate").get("reason"));
        assertEquals("MALFORMED_MIME",decision("malformed").get("reason"));
        assertEquals(7,new ReportReviewStore(f.tx).unassignedCount());
        assertTrue(new ReportReviewStore(f.tx).list(f.actor,f.scope.campaignId()).isEmpty());
        assertEquals(before,f.tx.read(em -> rows(em,"select * from CampaignResult where organization_id<>?",f.scope.organizationId())));
        assertEquals(SimulationOutcome.UNDETERMINED,f.result().getOutcome());
    }
    @Test void opposingAndExpiredReportsRetainReasons() {
        new SimulationObservationService(f.orgs,f.clock).record(f.scope.organizationId(),f.scope.campaignId(),f.scope.simulationId(),SimulationEventType.CLICKED,"test","click");
        valid("after-click",f.initial().observedMessageId()); reports.processMailbox(REPORTER);
        assertEquals("TERMINAL_OUTCOME",decision("after-click").get("reason"));
        assertEquals(SimulationOutcome.FAILED,f.result().getOutcome());
        f.clock.now=f.tx.read(em -> em.find(CampaignResult.class,f.scope.simulationId()).getCampaign().getSchedule().getEndsAt());
        valid("late",f.initial().observedMessageId()); reports.processMailbox(REPORTER);
        assertEquals("EXPIRED",decision("late").get("reason"));
        assertEquals(SimulationOutcome.FAILED,f.result().getOutcome());
        assertEquals(3,count("SimulationEvent"));
    }
    @Test void exactExpiryWithoutSchedulerProducesNoResponse() {
        f.clock.now=f.tx.read(em -> em.find(CampaignResult.class,f.scope.simulationId()).getCampaign().getSchedule().getEndsAt());
        valid("expiry",f.initial().observedMessageId()); reports.processMailbox(REPORTER);
        assertEquals("EXPIRED",decision("expiry").get("reason"));
        assertEquals(SimulationOutcome.NO_RESPONSE,f.result().getOutcome());
    }
    @Test void pausedReportCountsAndTenantReviewRejectsForeignCampaignAndUnassignedAnalyst() {
        f.lifecycle.pause(f.scope.campaignId()); valid("paused",f.initial().observedMessageId()); reports.processMailbox(REPORTER);
        assertEquals(SimulationOutcome.SUCCESSFUL_DETECTION,f.result().getOutcome());
        var other=f.tx.read(em -> rows(em,"select id,organization_id from Campaign where organization_id<>?",f.scope.organizationId()).getFirst());
        var store=new ReportReviewStore(f.tx);
        assertThrows(ResourceNotFoundException.class,() -> store.list(f.actor,((Number)other.get("id")).longValue()));
        long org=((Number)other.get("organization_id")).longValue();
        var analyst=f.orgs.read(org,s -> ActorContext.from(s.findByOrganizationAndEmail("analyst@b.example.invalid").orElseThrow()));
        assertTrue(store.list(analyst,((Number)other.get("id")).longValue()).isEmpty());
        assertThrows(ResourceNotFoundException.class,() -> store.list(analyst,f.scope.campaignId()));
    }
    @Test void reportsOnSendingMailboxNeverBecomeEmployeeAiInput() {
        String raw=mime(f.initial().recipient(),embedded(f.initial().observedMessageId()))
                .replace("Subject: Forged arbitrary subject","In-Reply-To: "+f.initial().observedMessageId()+"\r\nSubject: Report");
        receive(GmailOutboundTest.MAILBOX,"report-as-reply",raw);
        new ReplyIngestion(f.tx,f.clock).processMailbox(GmailOutboundTest.MAILBOX);
        assertEquals(0,count("ChatMessage")); assertTrue(f.jobs.inputs(f.scope).isEmpty());
    }
    @Test void anotherOrganizationsAttachmentCannotBeReportedByThisParticipant() {
        long foreignCampaign=f.tx.inTransaction(em -> {
            var r=rows(em,"select id,organization_id,campaign_id from CampaignResult where organization_id<>? limit 1",f.scope.organizationId()).getFirst();
            var c=em.find(Campaign.class,((Number)r.get("campaign_id")).longValue());
            JpaDurableWorkRepository.initial(em,c,f.clock.instant());
            update(em,"update OutboundJob set state='SENT',sent_at=?,mailbox_id=?,observed_message_id=? where simulation_id=?",
                    f.clock.instant(),GmailOutboundTest.MAILBOX,"<foreign@invalid>",r.get("id"));
            return ((Number)r.get("campaign_id")).longValue();
        });
        var before=f.tx.read(em -> rows(em,"select * from CampaignResult where campaign_id=?",foreignCampaign));
        valid("foreign","<foreign@invalid>"); reports.processMailbox(REPORTER);
        assertEquals("WRONG_REPORTER",decision("foreign").get("reason"));
        assertNull(decision("foreign").get("organization_id"));
        assertEquals(0,count("SimulationEvent"));
        assertEquals(before,f.tx.read(em -> rows(em,"select * from CampaignResult where campaign_id=?",foreignCampaign)));
    }
    @Test void malformedOuterIdentityCannotOverrideDurableParserRejection() {
        receive("outer-duplicate",mime(f.initial().recipient(),embedded(f.initial().observedMessageId()))
                .replace("Message-ID: <report@employee.invalid>","Message-ID: <report@employee.invalid>\r\nMessage-ID: <duplicate@invalid>"));
        reports.processMailbox(REPORTER);
        assertEquals("MALFORMED_MIME",decision("outer-duplicate").get("reason"));
        assertNull(decision("outer-duplicate").get("organization_id"));
        assertEquals(0,count("SimulationEvent"));
    }
    @Test void concurrentReportDeliveryCreatesOneEvent() throws Exception {
        valid("concurrent",f.initial().observedMessageId());
        try(var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(() -> reports.ingest(REPORTER,"concurrent"));
            var b=pool.submit(() -> new ReportIngestion(new JpaUnitOfWork(f.db.factory),f.clock,ReportMime.DEFAULT_LIMITS).ingest(REPORTER,"concurrent"));
            a.get(10,TimeUnit.SECONDS); b.get(10,TimeUnit.SECONDS);
        }
        assertEquals(1,count("ReportDecision")); assertEquals(1,count("SimulationEvent"));
    }
    @Test void failedEventTransactionRollsBackDecisionAndCanRetry() {
        valid("rollback",f.initial().observedMessageId());
        var clock=new java.time.Clock() {
            int calls;
            public java.time.ZoneId getZone() { return java.time.ZoneOffset.UTC; }
            public java.time.Clock withZone(java.time.ZoneId zone) { return this; }
            public java.time.Instant instant() {
                if (++calls > 1) throw new IllegalStateException("Injected event failure after decision insert");
                return f.clock.instant();
            }
        };
        assertThrows(RuntimeException.class,() -> new ReportIngestion(f.tx,clock,ReportMime.DEFAULT_LIMITS).ingest(REPORTER,"rollback"));
        assertEquals(0,count("ReportDecision")); assertEquals(0,count("SimulationEvent"));
        reports.processMailbox(REPORTER); assertEquals(1,count("ReportDecision"));
    }
}

