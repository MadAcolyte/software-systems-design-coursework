package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.service.exception.ResourceNotFoundException;

import org.junit.jupiter.api.*;
import java.io.ByteArrayOutputStream;
import java.util.*;
import java.util.concurrent.*;
import phishing_simulation.com.phishing_simulation_system.backend.gmail.*;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.*;
import static org.junit.jupiter.api.Assertions.*;
import static phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.WorkSql.*;

class WorkRecoveryTest {
    GmailOutboundTest f;
    WorkRecoveryStore store;
    @BeforeEach void setup() { f=new GmailOutboundTest(); f.setup(); store=new WorkRecoveryStore(f.tx); }
    @AfterEach void close() { f.close(); }
    void retry() { store.retry(f.actor,f.scope.simulationId(),f.initial().id(),false,"Provider configuration fixed",f.clock.instant()); }
    void uncertain() { f.gmail.disconnect=true; assertFalse(f.service().dispatch(f.scope,f.initial().id())); assertEquals(Delivery.UNCERTAIN,f.initial().state()); }
    GmailTransport lookup(List<GmailTransport.Observed> matches) {
        return new GmailTransport() {
            public String mailbox() { f.tx.requireOutsideTransaction(); return GmailOutboundTest.MAILBOX; }
            public Accepted send(byte[] raw,String thread) { fail("Reconciliation must never send"); return null; }
            public Observed fetch(String id) { return null; }
            public List<Observed> findSent(String id) { f.tx.requireOutsideTransaction(); assertEquals(f.initial().messageId(),id); return matches; }
        };
    }
    GmailTransport.Observed matching() throws Exception {
        var sent=f.gmail.sent.values().iterator().next();
        var mime=GmailOutboundTest.parse(sent.raw()); mime.setHeader("Message-ID",f.initial().messageId());
        var bytes=new ByteArrayOutputStream(); mime.writeTo(bytes);
        return new GmailTransport.Observed(sent.id(),sent.threadId(),sent.labels(),bytes.toByteArray());
    }
    String reconciliationStatus() { return f.tx.read(em -> (String)rows(em,"select status from WorkReconciliation order by attempted_at desc").getFirst().get("status")); }
    @Test void acceptanceBeforeLocalCommitReconcilesOriginalJobWithoutResend() throws Exception {
        uncertain(); var id=f.initial().id(); var body=f.initial().mimeBase64();
        var reconciler=new GmailReconciler(store,lookup(List.of(matching())),f.clock);
        reconciler.tick(); reconciler.tick();
        assertEquals("CONFIRMED",reconciliationStatus()); assertEquals(Delivery.SENT,f.initial().state());
        assertEquals(id,f.initial().id()); assertEquals(body,f.initial().mimeBase64()); assertEquals(1,f.gmail.sends);
        assertNotNull(f.result().getSentAt()); assertThrows(IllegalStateException.class,this::retry);
        assertEquals(1,f.initial().attempts());
    }
    @Test void emptySearchRemainsUnresolvedUntilEventuallyVisible() throws Exception {
        uncertain(); new GmailReconciler(store,lookup(List.of()),f.clock).tick();
        assertEquals("UNRESOLVED",reconciliationStatus()); assertEquals(Delivery.UNCERTAIN,f.initial().state());
        assertThrows(IllegalStateException.class,this::retry); assertFalse(f.service().dispatch(f.scope,f.initial().id()));
        new GmailReconciler(store,lookup(List.of(matching())),f.clock).tick();
        assertEquals(Delivery.SENT,f.initial().state()); assertEquals(1,f.gmail.sends);
    }
    @Test void multipleOrContradictoryMatchesNeverProveSendOrFailure() throws Exception {
        uncertain(); var match=matching();
        new GmailReconciler(store,lookup(List.of(match,match)),f.clock).tick();
        assertEquals("MULTIPLE_MATCHES",reconciliationStatus()); assertEquals(Delivery.UNCERTAIN,f.initial().state());
        // Live task1 evidence: a rewritten ID without a receipt cannot be inferred by content alone.
        f.clock.now=f.clock.now.plusSeconds(1);
        new GmailReconciler(store,lookup(List.copyOf(f.gmail.sent.values())),f.clock).tick();
        assertEquals("CONTRADICTORY_MATCH",reconciliationStatus()); assertThrows(IllegalStateException.class,this::retry);
        assertEquals(1,f.gmail.sends);
    }
    @Test void confirmedFailureRetriesExactPersistedIdentityAndBytes() {
        f.gmail.reject=true; assertFalse(f.service().dispatch(f.scope,f.initial().id()));
        var before=f.initial(); retry(); assertThrows(IllegalStateException.class,this::retry);
        f.gmail.reject=false; assertTrue(f.service().dispatch(f.scope,before.id()));
        assertEquals(before.mimeBase64(),f.initial().mimeBase64()); assertEquals(before.messageId(),f.initial().messageId());
        assertEquals(2,f.initial().attempts()); assertEquals(2,f.gmail.sends);
    }
    @Test void concurrentRequestsQueueAtMostOneExecutableRetry() throws Exception {
        f.gmail.reject=true; f.service().dispatch(f.scope,f.initial().id());
        try (var pool=Executors.newFixedThreadPool(2)) {
            Callable<Boolean> call=() -> { try { retry(); return true; } catch (IllegalStateException expected) { return false; } };
            var results=pool.invokeAll(List.of(call,call));
            assertEquals(1,results.stream().filter(r -> { try { return r.get(); } catch (Exception e) { throw new AssertionError(e); } }).count());
        }
        assertEquals(Delivery.PENDING,f.initial().state()); assertEquals(1,f.initial().attempts());
        assertEquals(2,f.tx.read(em -> rows(em,"select * from WorkRetry").size()).intValue());
    }
    @Test void expiredPausedTerminalAndWrongParentCannotQueue() {
        f.gmail.reject=true; f.service().dispatch(f.scope,f.initial().id());
        f.lifecycle.pause(f.scope.campaignId()); assertThrows(IllegalStateException.class,this::retry);
        f.lifecycle.resume(f.scope.campaignId());
        long other=f.jobs.jobs(f.scope).getFirst().scope().simulationId()+99999;
        assertThrows(ResourceNotFoundException.class,() -> store.retry(f.actor,other,f.initial().id(),false,"fix",f.clock.instant()));
        f.clock.now=f.clock.now.plusSeconds(999999); var before=f.result().getOutcome();
        assertThrows(IllegalStateException.class,this::retry); assertEquals(before,f.result().getOutcome());
        assertEquals(Delivery.FAILED,f.initial().state()); assertEquals(1,f.gmail.sends);
    }
    @Test void terminalStateAfterQueueIsRecheckedBeforeDispatch() {
        f.gmail.reject=true; f.service().dispatch(f.scope,f.initial().id()); retry();
        f.lifecycle.complete(f.scope.campaignId()); f.gmail.reject=false;
        assertFalse(f.service().dispatch(f.scope,f.initial().id())); assertEquals(1,f.gmail.sends);
    }
}
