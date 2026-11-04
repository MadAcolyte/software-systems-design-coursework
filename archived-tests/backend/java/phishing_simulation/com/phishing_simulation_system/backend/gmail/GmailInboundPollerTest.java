package phishing_simulation.com.phishing_simulation_system.backend.gmail;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.*;
import java.io.ByteArrayOutputStream;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.MailboxWorkStore;
import phishing_simulation.com.phishing_simulation_system.support.JpaTestDatabase;
import static org.junit.jupiter.api.Assertions.*;

class GmailInboundPollerTest {
    JpaTestDatabase db; MailboxWorkStore store; Instant now = Instant.parse("2026-10-22T10:00:00Z");
    @BeforeEach void setUp() { db = new JpaTestDatabase(); store = new MailboxWorkStore(db.work()); }
    @AfterEach void tearDown() { db.close(); }
    @Test void pagesAreStoredOnceAndCursorAdvancesAfterEachDurablePage() {
        var message = observed("gmail-1", "employee@example.invalid", "Hello");
        var provider = new Fake(List.of(new GmailInboundTransport.Page("c1", false, List.of(message)),
                new GmailInboundTransport.Page("c2", true, List.of(message))));
        var poller = new GmailInboundPoller(store, List.of(new GmailInboundPoller.Mailbox("shared", provider)), Clock.fixed(now, ZoneOffset.UTC));
        poller.pollAll(); poller.pollAll();
        assertEquals(1, count("InboundWork"));
        assertEquals(new MailboxWorkStore.Cursor("c2", 2), store.cursor("shared"));
        assertEquals("HEALTHY", store.status("shared").state());
    }
    @Test void expiredCursorResynchronizesAndFailureLeavesCursorAtLastSafeCheckpoint() {
        var message = observed("gmail-2", "employee@example.invalid", "Hello");
        var provider = new Fake(List.of(new GmailInboundTransport.Page("full", true, List.of(message))));
        store.register("shared", now); store.checkpoint("shared", 0, "expired", List.of(), now);
        provider.expired = true;
        var poller = new GmailInboundPoller(store, List.of(new GmailInboundPoller.Mailbox("shared", provider)), Clock.fixed(now, ZoneOffset.UTC));
        poller.pollAll();
        assertEquals(new MailboxWorkStore.Cursor(null, 2), store.cursor("shared"));
        assertEquals("ERROR", store.status("shared").state());
        provider.expired = false;
        new GmailInboundPoller(store, List.of(new GmailInboundPoller.Mailbox("shared", provider)),
                Clock.offset(Clock.fixed(now, ZoneOffset.UTC), Duration.ofMinutes(1))).pollAll();
        assertEquals(1, count("InboundWork"));
        assertEquals(new MailboxWorkStore.Cursor("full", 3), store.cursor("shared"));
    }
    @Test void automaticRepliesAreQuarantinedWithReason() throws Exception {
        var raw = new MimeMessage(Session.getInstance(new Properties()));
        raw.setFrom("mailer@example.invalid"); raw.setRecipients(jakarta.mail.Message.RecipientType.TO, "shared@example.invalid");
        raw.setHeader("Auto-Submitted", "auto-replied"); raw.setText("automatic"); raw.saveChanges();
        var observed = new GmailTransport.Observed("gmail-auto", "thread", Set.of("INBOX"), bytes(raw));
        var provider = new Fake(List.of(new GmailInboundTransport.Page("done", true, List.of(observed))));
        new GmailInboundPoller(store, List.of(new GmailInboundPoller.Mailbox("shared@example.invalid", provider)), Clock.fixed(now, ZoneOffset.UTC)).pollAll();
        assertEquals("AUTOMATIC_REPLY", store.quarantine("shared@example.invalid", 10).getFirst().message().quarantineReason());
    }
    @Test void restartReplaysCommittedPagesAndRollsBackFailedPersistenceWithoutSkipping() {
        var first = observed("first","employee@example.invalid","first");
        var bad = observed("x".repeat(129),"employee@example.invalid","bad");
        var provider = new Fake(List.of(new GmailInboundTransport.Page("page1",false,List.of(first)),
                new GmailInboundTransport.Page("page2",true,List.of(observed("second","employee@example.invalid","second"),bad))));
        poller("shared",provider,now).pollAll();
        assertEquals(1,count("InboundWork"));
        assertEquals("page1",store.cursor("shared").value());
        assertEquals("ERROR",store.status("shared").state());
        // A restarted provider deliberately replays page1, as if the previous checkpoint was lost.
        var replay = new Fake(List.of(new GmailInboundTransport.Page("page2",true,List.of(first,
                observed("second","employee@example.invalid","second")))));
        poller("shared",replay,now.plusSeconds(5)).pollAll();
        assertEquals(2,count("InboundWork")); assertEquals(2,count("ProviderMessageIdentity"));
        assertEquals("page2",store.cursor("shared").value()); assertEquals("HEALTHY",store.status("shared").state());
    }
    @Test void crashAfterAtomicCommitResumesFromPersistedPageAndDoesNotDuplicate() {
        var first = observed("first","employee@example.invalid","first");
        var calls = new AtomicInteger();
        GmailInboundTransport provider = cursor -> {
            db.work().requireOutsideTransaction();
            if (calls.getAndIncrement() == 0) return new GmailInboundTransport.Page("page1",false,List.of(first));
            assertEquals("page1",store.cursor("shared").value());
            throw new AssertionError("simulated process stop after commit");
        };
        assertThrows(AssertionError.class,() -> poller("shared",provider,now).pollAll());
        var restartedStore = new MailboxWorkStore(new phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork(db.factory()));
        var restarted = new GmailInboundPoller(restartedStore,List.of(new GmailInboundPoller.Mailbox("shared",
                cursor -> { assertEquals("page1",cursor); return new GmailInboundTransport.Page("done",true,List.of(first)); })),
                Clock.fixed(now,ZoneOffset.UTC));
        restarted.pollAll();
        assertEquals(1,count("InboundWork")); assertEquals("done",store.cursor("shared").value());
    }
    @Test void providerFailurePreservesCursorAndBackoffSurvivesRestartAndCapsAtFiveMinutes() {
        store.register("shared",now); store.checkpoint("shared",0,"safe",List.of(),now);
        var calls = new AtomicInteger();
        GmailInboundTransport provider = cursor -> { calls.incrementAndGet(); throw new java.io.IOException("private provider body"); };
        Instant time = now;
        for (long delay : new long[]{5,10,20,40,80,160,300,300}) {
            poller("shared",provider,time).pollAll();
            assertEquals("safe",store.cursor("shared").value());
            assertEquals(time.plusSeconds(delay),store.status("shared").retryAt());
            assertFalse(store.status("shared").failureReason().contains("private"));
            int before = calls.get();
            poller("shared",provider,time.plusSeconds(delay-1)).pollAll();
            assertEquals(before,calls.get());
            time = time.plusSeconds(delay);
        }
    }
    @Test void overlappingPollsAreSkippedWhileOtherMailboxesKeepTheirOwnCursor() throws Exception {
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1); var calls = new AtomicInteger();
        GmailInboundTransport slow = cursor -> {
            calls.incrementAndGet(); entered.countDown(); assertTrue(release.await(5,TimeUnit.SECONDS));
            return new GmailInboundTransport.Page("slow",true,List.of());
        };
        var poller = new GmailInboundPoller(store,List.of(new GmailInboundPoller.Mailbox("sender",slow),
                new GmailInboundPoller.Mailbox("reporter",cursor -> new GmailInboundTransport.Page("report",true,List.of()))),
                Clock.fixed(now,ZoneOffset.UTC));
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var running = pool.submit(() -> poller.pollNow("sender"));
            try {
                assertTrue(entered.await(5,TimeUnit.SECONDS));
                poller.pollNow("sender"); poller.pollNow("reporter");
                assertEquals("report",store.cursor("reporter").value()); assertEquals(1,calls.get());
            } finally { release.countDown(); }
            running.get(5,TimeUnit.SECONDS);
        }
        assertEquals("slow",store.cursor("sender").value());
    }
    @Test void outerTransactionCannotEncloseProviderCall() {
        var calls = new AtomicInteger();
        assertThrows(IllegalStateException.class,() -> db.work().inTransaction(em -> {
            poller("shared",cursor -> { calls.incrementAndGet(); return null; },now).pollAll(); return null;
        }));
        assertEquals(0,calls.get());
    }
    @Test void scheduledMailboxesStartIndependentlyAndShutdownInterruptsProviderCalls() throws Exception {
        var entered = new CountDownLatch(2); var stopped = new CountDownLatch(2);
        var block = new CountDownLatch(1); var calls = new AtomicInteger();
        GmailInboundTransport provider = cursor -> {
            calls.incrementAndGet(); entered.countDown();
            try { block.await(); return new GmailInboundTransport.Page("done",true,List.of()); }
            finally { stopped.countDown(); }
        };
        var poller = new GmailInboundPoller(store,List.of(new GmailInboundPoller.Mailbox("sender",provider),
                new GmailInboundPoller.Mailbox("reporter",provider)),Clock.fixed(now,ZoneOffset.UTC));
        try {
            poller.start(); poller.start();
            assertTrue(entered.await(10,TimeUnit.SECONDS),"Both scheduled mailboxes must enter independently");
            assertEquals(2,calls.get());
        } finally { poller.close(); }
        assertTrue(stopped.await(10,TimeUnit.SECONDS),"Shutdown interrupts provider calls");
        assertEquals("ERROR",store.status("sender").state());
        assertEquals("ERROR",store.status("reporter").state());
    }
    private GmailInboundPoller poller(String mailbox, GmailInboundTransport provider, Instant time) {
        return new GmailInboundPoller(store,List.of(new GmailInboundPoller.Mailbox(mailbox,provider)),Clock.fixed(time,ZoneOffset.UTC));
    }
    private long count(String table) { return db.work().read(em -> ((Number) em.createNativeQuery("select count(*) from " + table).getSingleResult()).longValue()); }
    private static GmailTransport.Observed observed(String id, String sender, String body) {
        try { var m = new MimeMessage(Session.getInstance(new Properties())); m.setFrom(sender); m.setText(body); m.saveChanges(); return new GmailTransport.Observed(id, "thread", Set.of("INBOX"), bytes(m)); }
        catch (Exception e) { throw new RuntimeException(e); }
    }
    private static byte[] bytes(MimeMessage message) throws Exception { var out = new ByteArrayOutputStream(); message.writeTo(out); return out.toByteArray(); }
    static final class Fake implements GmailInboundTransport {
        final List<Page> pages; int index; boolean expired;
        Fake(List<Page> pages) { this.pages = pages; }
        public Page sync(String cursor) throws Exception {
            if (expired) throw new ExpiredGmailCursorException();
            if (index >= pages.size()) return new Page(cursor, true, List.of());
            return pages.get(index++);
        }
    }
}
