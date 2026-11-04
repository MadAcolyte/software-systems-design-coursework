package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext;
import phishing_simulation.com.phishing_simulation_system.service.campaign.AnalystSimulationService;
import phishing_simulation.com.phishing_simulation_system.service.exception.ResourceNotFoundException;

import jakarta.mail.*;
import jakarta.mail.internet.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import phishing_simulation.com.phishing_simulation_system.backend.gmail.*;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import phishing_simulation.com.phishing_simulation_system.domain.repository.*;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.*;
import phishing_simulation.com.phishing_simulation_system.support.TwoOrganizationFixture;
import java.io.*;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.WorkSql.*;

class GmailOutboundTest {
    static final String MAILBOX="sender@example.invalid";
    TwoOrganizationFixture db;
    JpaUnitOfWork tx;
    JpaDurableWorkRepository jobs;
    OrganizationRepository orgs;
    Scope scope;
    ActorContext actor;
    MutableClock clock;
    FakeGmail gmail;
    AnalystSimulationService lifecycle;
    static class MutableClock extends Clock {
        volatile Instant now;
        MutableClock(Instant now) { this.now=now; }
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return this; }
        public Instant instant() { return now; }
    }
    @BeforeEach void setup() {
        db=new TwoOrganizationFixture(); tx=new JpaUnitOfWork(db.factory); jobs=new JpaDurableWorkRepository(tx);
        orgs=new JpaOrganizationRepository(tx);
        long org=tx.read(em -> em.createQuery("select o.id from Organization o where o.code='a'",Long.class).getSingleResult());
        actor=orgs.read(org,s -> ActorContext.from(s.findByOrganizationAndEmail("analyst@a.example.invalid").orElseThrow()));
        var campaign=orgs.read(org,s -> s.findForAnalyst(actor.userId()).getFirst());
        scope=new Scope(org,campaign.getId(),campaign.getTargets().getFirst().getId());
        clock=new MutableClock(campaign.getSchedule().getStartsAt());
        lifecycle=new AnalystSimulationService(orgs,actor,clock); lifecycle.start(scope.campaignId());
        gmail=new FakeGmail();
    }
    @AfterEach void close() { db.close(); }
    Job initial() { return jobs.jobs(scope).stream().filter(j -> j.inboundId() == null).findFirst().orElseThrow(); }
    CampaignResult result() { return tx.read(em -> em.find(CampaignResult.class,scope.simulationId())); }
    GmailOutboundService service() { return new GmailOutboundService(tx,jobs,clock,new GmailApiSender(gmail),MAILBOX,"http://localhost:8080"); }
    void snapshot(String subject,String body) {
        tx.inTransaction(em -> { update(em,"update OutboundJob set subject_snapshot=?,body_snapshot=? where id=?",subject,body,initial().id()); return null; });
    }
    Job reply(String id, String candidate) {
        var mailbox=new MailboxWorkStore(tx); mailbox.register(MAILBOX,clock.instant());
        var cursor=mailbox.cursor(MAILBOX);
        mailbox.checkpoint(MAILBOX,cursor.version(),id,List.of(new MailboxWorkStore.Received(id,initial().threadId(),"<"+id+"@employee.invalid>",
                initial().observedMessageId(),initial().recipient(),"Re: "+initial().subject(),"employee reply",clock.instant())),clock.instant());
        var input=jobs.accept(scope,MAILBOX,id); jobs.commitInput(scope,input.id(),clock.instant());
        var claim=jobs.claimInput(scope,input.id(),clock.instant(),Duration.ofSeconds(30)).orElseThrow();
        return jobs.completeAi(scope,input.id(),claim.claimToken(),candidate,"all true",true,null,clock.instant()).orElseThrow();
    }
    class FakeGmail implements GmailTransport {
        int sends;
        boolean reject, disconnect, metadataFailure, wrongProfile, wrongRaw;
        Runnable afterSend=() -> {};
        final Map<String,Observed> sent=new HashMap<>();
        String requestedThread;
        @Override public String mailbox() { tx.requireOutsideTransaction(); return wrongProfile ? "other@example.invalid" : MAILBOX; }
        @Override public Accepted send(byte[] raw,String thread) throws Exception {
            tx.requireOutsideTransaction(); sends++; requestedThread=thread;
            Job persisted=jobs.jobs(scope).stream().filter(j -> j.state() == Delivery.SENDING).findFirst().orElseThrow();
            assertArrayEquals(Base64.getDecoder().decode(persisted.mimeBase64()),raw,"MIME was committed before send");
            if (reject) throw new Rejected();
            String id="gmail-"+sends, threadId=thread == null ? "thread-1" : thread;
            MimeMessage mime=parse(raw); mime.setHeader("Message-ID","<observed-"+sends+"@mail.gmail.com>");
            if (wrongRaw) mime.setSubject("unrelated");
            var bytes=new ByteArrayOutputStream(); mime.writeTo(bytes);
            sent.put(id,new Observed(id,threadId,Set.of("SENT"),bytes.toByteArray()));
            afterSend.run();
            if (disconnect) throw new IOException("lost acceptance response");
            return new Accepted(id,threadId);
        }
        @Override public Observed fetch(String id) throws Exception {
            tx.requireOutsideTransaction();
            if (metadataFailure) throw new IOException("metadata unavailable");
            return sent.get(id);
        }
    }
    static MimeMessage parse(byte[] raw) throws Exception {
        return new MimeMessage(Session.getInstance(new Properties()),new ByteArrayInputStream(raw));
    }
    @Test void initialAndReplyPersistExactMimeAndAllCorrelationWithRewrittenIds() throws Exception {
        Job before=initial();
        var tokens=orgs.read(scope.organizationId(),s -> s.campaign(scope.campaignId()).orElseThrow().getTargets().stream().map(CampaignResult::getTrackingToken).toList());
        assertEquals(3,new HashSet<>(tokens).size());
        assertNotNull(before.scenario()); assertNotNull(before.persona());
        assertTrue(service().dispatch(scope,before.id()));
        Job sent=initial(); assertEquals(before.messageId(),sent.messageId());
        assertEquals("<observed-1@mail.gmail.com>",sent.observedMessageId());
        assertEquals(MAILBOX,sent.mailboxId()); assertEquals("gmail-1",sent.gmailId()); assertEquals("thread-1",sent.threadId());
        assertEquals(clock.instant(),sent.sentAt()); assertEquals(clock.instant(),result().getSentAt());
        assertEquals(SimulationOutcome.UNDETERMINED,result().getOutcome()); assertEquals(Delivery.SENT,sent.state());
        var mime=parse(Base64.getDecoder().decode(sent.mimeBase64()));
        assertEquals(sent.messageId(),mime.getMessageID()); assertTrue(mime.isMimeType("text/plain"));
        assertEquals("Review your account using http://localhost:8080/t/"+result().getTrackingToken(),mime.getContent());
        assertFalse(service().dispatch(scope,sent.id()));
        var reply=reply("employee-1","Please review {{TRAINING_LINK}}");
        tx.inTransaction(em -> { update(em,"update InboundWork set reference_ids=? where id=?",
                sent.observedMessageId()+" <earlier-employee@employee.invalid>",reply.inboundId()); return null; });
        assertEquals(0,jobs.sentAiReplyCount(scope)); assertTrue(service().dispatch(scope,reply.id()));
        var delivered=jobs.job(scope,reply.id()).orElseThrow();
        assertEquals(sent.threadId(),gmail.requestedThread); assertEquals(sent.subject(),delivered.renderedSubject());
        assertEquals("<employee-1@employee.invalid>",delivered.inReplyTo());
        assertEquals("<observed-1@mail.gmail.com> <earlier-employee@employee.invalid> <employee-1@employee.invalid>",delivered.references());
        assertEquals("<observed-2@mail.gmail.com>",delivered.observedMessageId());
        assertEquals(1,jobs.sentAiReplyCount(scope)); assertFalse(service().dispatch(scope,reply.id())); assertEquals(2,gmail.sends);
        assertEquals(SimulationOutcome.UNDETERMINED,result().getOutcome());
    }
    @Test void confirmedRejectionAndPreflightMismatchNeverSetSentTimestamp() {
        gmail.reject=true; assertFalse(service().dispatch(scope,initial().id()));
        assertEquals(Delivery.FAILED,initial().state()); assertNull(initial().sentAt()); assertNull(result().getSentAt());
        assertFalse(service().dispatch(scope,initial().id())); assertEquals(1,gmail.sends);
    }
    @Test void wrongOAuthMailboxFailsBeforeSending() {
        gmail.wrongProfile=true; assertFalse(service().dispatch(scope,initial().id()));
        assertEquals(Delivery.FAILED,initial().state()); assertEquals(0,gmail.sends); assertNull(result().getSentAt());
    }
    @Test void lostReceiptStaysUncertainAcrossRestartAndNeverResends() {
        gmail.disconnect=true; assertFalse(service().dispatch(scope,initial().id()));
        assertEquals(Delivery.UNCERTAIN,initial().state()); assertNull(initial().sentAt()); assertNull(result().getSentAt());
        clock.now=clock.now.plusSeconds(300); jobs=new JpaDurableWorkRepository(new JpaUnitOfWork(db.factory));
        jobs.recover(scope,clock.instant());
        assertFalse(service().dispatch(scope,initial().id())); assertEquals(1,gmail.sends); assertEquals(1,gmail.sent.size());
    }
    @Test void knownAcceptanceSurvivesMetadataFailureWithoutInventingObservedId() {
        gmail.metadataFailure=true; assertTrue(service().dispatch(scope,initial().id()));
        assertEquals(Delivery.SENT,initial().state()); assertNull(initial().observedMessageId()); assertTrue(initial().reviewRequired());
        assertNotNull(result().getSentAt()); assertFalse(service().dispatch(scope,initial().id())); assertEquals(1,gmail.sends);
    }
    @Test void mismatchingProviderRawIsNotCorrelationEvidence() {
        gmail.wrongRaw=true; assertTrue(service().dispatch(scope,initial().id()));
        assertNull(initial().observedMessageId()); assertTrue(initial().reviewRequired());
    }
    @Test void expiryDuringCallRecordsAcceptanceAndPreservesFinalizedUnsentOutcome() {
        gmail.afterSend=() -> {
            clock.now=orgs.read(scope.organizationId(),s -> s.campaign(scope.campaignId()).orElseThrow().getSchedule().getEndsAt());
            orgs.inTransaction(scope.organizationId(),s -> { s.lockResult(scope.campaignId(),scope.simulationId()).expire(clock.instant()); return null; });
        };
        assertTrue(service().dispatch(scope,initial().id()));
        assertEquals(Delivery.SENT,initial().state()); assertTrue(initial().reviewRequired()); assertTrue(result().isAnalystReviewRequired());
        assertNotNull(result().getSentAt()); assertEquals(SimulationState.CANCELLED,result().getState());
        assertEquals(SimulationOutcome.UNDETERMINED,result().getOutcome());
    }
    @Test void pauseDuringCallIsFlaggedAndDoesNotLoseAcceptance() {
        gmail.afterSend=() -> lifecycle.pause(scope.campaignId());
        assertTrue(service().dispatch(scope,initial().id())); assertTrue(initial().reviewRequired());
        assertTrue(result().isAnalystReviewRequired()); assertNotNull(result().getSentAt());
    }
    @Test void receiptAfterLeaseRecoveryIsAcceptedWithoutAnotherSend() {
        gmail.afterSend=() -> { clock.now=clock.now.plusSeconds(120); jobs.recover(scope,clock.instant()); };
        assertTrue(service().dispatch(scope,initial().id()));
        assertEquals(Delivery.SENT,initial().state()); assertTrue(initial().reviewRequired()); assertEquals(1,gmail.sends);
    }
    @Test void receiptPersistenceFailureBecomesUncertainAndDoesNotSetDomainDelivery() {
        var mailbox=new MailboxWorkStore(tx); mailbox.register(MAILBOX,clock.instant());
        mailbox.checkpoint(MAILBOX,0,"cursor",List.of(new MailboxWorkStore.Received("gmail-1","t","<incoming@example.invalid>",null,
                "employee@example.invalid","subject","body",clock.instant())),clock.instant());
        assertFalse(service().dispatch(scope,initial().id()));
        assertEquals(Delivery.UNCERTAIN,initial().state()); assertNull(result().getSentAt()); assertNull(initial().sentAt());
        assertFalse(service().dispatch(scope,initial().id())); assertEquals(1,gmail.sends);
    }
    @Test void terminalSimulationAndUnsafeAiCandidateCannotSendReply() {
        assertTrue(service().dispatch(scope,initial().id()));
        Job unsafe=reply("unsafe","Enter your password at https://evil.invalid");
        assertFalse(service().dispatch(scope,unsafe.id())); assertEquals(0,jobs.sentAiReplyCount(scope));
        assertEquals(Delivery.FAILED,jobs.job(scope,unsafe.id()).orElseThrow().state());
        orgs.inTransaction(scope.organizationId(),s -> { s.lockResult(scope.campaignId(),scope.simulationId()).recordReported(clock.instant()); return null; });
        Job terminal=reply("late","Please review {{TRAINING_LINK}}");
        assertFalse(service().dispatch(scope,terminal.id())); assertEquals(1,gmail.sends);
        assertEquals(SimulationOutcome.SUCCESSFUL_DETECTION,result().getOutcome());
    }
    @Test void pausedExpiredAndTerminalSimulationsDoNotCallProvider() {
        lifecycle.pause(scope.campaignId()); assertFalse(service().dispatch(scope,initial().id()));
        lifecycle.resume(scope.campaignId());
        clock.now=orgs.read(scope.organizationId(),s -> s.campaign(scope.campaignId()).orElseThrow().getSchedule().getEndsAt());
        assertFalse(service().dispatch(scope,initial().id())); assertEquals(0,gmail.sends);
    }
    @Test void confirmedAiLimitAndTerminalChecksBlockFurtherDispatch() {
        assertTrue(service().dispatch(scope,initial().id()));
        for (int i=0;i<5;i++) assertTrue(service().dispatch(scope,reply("employee-"+i,"Please review {{TRAINING_LINK}}").id()));
        assertEquals(5,jobs.sentAiReplyCount(scope));
        Job sixth=reply("employee-six","Please review {{TRAINING_LINK}}");
        assertFalse(service().dispatch(scope,sixth.id())); assertEquals(6,gmail.sends);
        orgs.inTransaction(scope.organizationId(),s -> { s.lockResult(scope.campaignId(),scope.simulationId()).recordClicked(clock.instant()); return null; });
        assertFalse(service().dispatch(scope,sixth.id())); assertEquals(SimulationOutcome.FAILED,result().getOutcome());
    }
    @Test void unsafeTemplateAndHeadersFailBeforeProvider() {
        for (String content : List.of("<form><input name='password'/></form>","<img src='http://evil.invalid/pixel'/>",
                "<a href='https://evil.invalid'>click</a>","Visit https://evil.invalid", "Enter your password", "{{OTHER_LINK}}",
                "<!DOCTYPE root [<!ENTITY x SYSTEM 'file:///private'>]><p>&x;</p>")) {
            snapshot("Notice",content);
            assertThrows(IllegalArgumentException.class,() -> new OutgoingMime("http://localhost:8080").render(initial(),jobs.mailContext(scope,initial().id()),MAILBOX));
        }
        snapshot("Notice\r\nBcc: other@example.invalid","Review {{TRAINING_LINK}}");
        assertFalse(service().dispatch(scope,initial().id())); assertEquals(Delivery.FAILED,initial().state()); assertEquals(0,gmail.sends);
    }
    @Test void inertHtmlHasOnlyConfiguredTrackingLinksAndNoActiveMarkup() throws Exception {
        snapshot("Notice","<p>Please <b>review</b> <a href='{{TRAINING_LINK}}'>training</a>.</p>");
        assertTrue(service().dispatch(scope,initial().id()));
        var mime=parse(Base64.getDecoder().decode(initial().mimeBase64()));
        assertEquals("Please review http://localhost:8080/t/"+result().getTrackingToken()+" training.",mime.getContent());
        assertTrue(mime.isMimeType("text/plain"));
        assertThrows(IllegalArgumentException.class,() -> new OutgoingMime("https://evil.invalid"));
    }
    @Test void foreignScopeAndOuterTransactionAreRejectedWithoutProviderCalls() {
        assertThrows(ResourceNotFoundException.class,() -> service().dispatch(new Scope(scope.organizationId()+1,scope.campaignId(),scope.simulationId()),initial().id()));
        assertThrows(IllegalStateException.class,() -> tx.inTransaction(em -> service().dispatch(scope,initial().id())));
        assertEquals(0,gmail.sends);
    }
    @ParameterizedTest @ValueSource(strings={"mailbox_id","thread_id","sender_address","reference_ids"})
    void replyRequiresParticipantAndScopedMailboxThreadReferences(String column) {
        assertTrue(service().dispatch(scope,initial().id()));
        Job reply=reply("wrong-context","Please review {{TRAINING_LINK}}");
        tx.inTransaction(em -> { update(em,"update InboundWork set "+column+"=? where id=?","wrong",reply.inboundId()); return null; });
        assertFalse(service().dispatch(scope,reply.id())); assertEquals(1,gmail.sends);
        assertEquals(Delivery.PENDING,jobs.job(scope,reply.id()).orElseThrow().state());
    }
}
