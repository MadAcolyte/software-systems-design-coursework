package phishing_simulation.com.phishing_simulation_system.backend.gmail;

import jakarta.mail.Message;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.Job;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.WorkRecoveryStore;
import phishing_simulation.com.phishing_simulation_system.service.messaging.GmailSender;

import java.time.Clock;
import java.util.Base64;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import static phishing_simulation.com.phishing_simulation_system.backend.gmail.GmailApiSender.*;

/**
 * Lookup never sends. A lost receipt plus rewritten RFC ID deliberately stays unresolved.
 */
public final class GmailReconciler implements AutoCloseable {
    private final WorkRecoveryStore store;
    private final GmailTransport transport;
    private final Clock clock;
    private long cursor;
    private ScheduledExecutorService executor;

    public GmailReconciler(WorkRecoveryStore store, GmailTransport transport, Clock clock) {
        this.store = store;
        this.transport = transport;
        this.clock = clock;
    }

    public void reconcile(Job job) {
        store.requireOutsideTransaction();
        GmailSender.Receipt receipt = null;
        String status = "LOOKUP_FAILED";
        try {
            if (!Objects.equals(job.requestMailboxId(), transport.mailbox())) status = "MAILBOX_MISMATCH";
            else {
                String expected = job.observedMessageId() == null ? job.messageId() : job.observedMessageId();
                var matches = transport.findSent(expected);
                if (matches.isEmpty()) status = "UNRESOLVED";
                else if (matches.size() != 1) status = "MULTIPLE_MATCHES";
                else {
                    var match = matches.getFirst();
                    var actual = parse(match.raw());
                    var outgoing = parse(Base64.getDecoder().decode(job.mimeBase64()));
                    boolean valid = match.labels().contains("SENT") && match.id() != null && !match.id().isBlank()
                            && match.threadId() != null && !match.threadId().isBlank()
                            && Objects.equals(expected, one(actual, "Message-ID"))
                            && (job.sendThreadId() == null || job.sendThreadId().equals(match.threadId()))
                            && singleAddress(actual.getFrom(), job.requestMailboxId())
                            && singleAddress(actual.getRecipients(Message.RecipientType.TO), job.recipient())
                            && actual.getRecipients(Message.RecipientType.CC) == null && actual.getRecipients(Message.RecipientType.BCC) == null
                            && actual.isMimeType("text/plain") && Objects.equals(outgoing.getSubject(), actual.getSubject())
                            && canonicalBody(outgoing).equals(canonicalBody(actual))
                            && Objects.equals(job.inReplyTo(), one(actual, "In-Reply-To"))
                            && Objects.equals(job.references(), one(actual, "References"));
                    status = valid ? "CONFIRMED" : "CONTRADICTORY_MATCH";
                    if (valid)
                        receipt = new GmailSender.Receipt(job.requestMailboxId(), match.id(), match.threadId(), expected);
                }
            }
        } catch (Exception unavailable) {
            status = "LOOKUP_FAILED";
        }
        try {
            store.reconcile(job, receipt, status, clock.instant());
        } catch (RuntimeException conflict) {
            store.reconcile(job, null, "RECEIPT_CONFLICT", clock.instant());
        }
    }

    public synchronized void tick() {
        var jobs = store.uncertain(cursor, 20);
        for (var job : jobs) {
            cursor = job.scope().simulationId();
            reconcile(job);
        }
        if (jobs.size() < 20) cursor = 0;
    }

    public synchronized void start() {
        if (executor != null) return;
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            var t = new Thread(r, "mvp-reconciliation");
            t.setDaemon(true);
            return t;
        });
        executor.scheduleWithFixedDelay(() -> {
            try {
                tick();
            } catch (RuntimeException ignored) { /* Durable work remains uncertain. */ }
        }, 5, 30, TimeUnit.SECONDS);
    }

    @Override
    public synchronized void close() {
        if (executor != null) executor.shutdownNow();
    }
}
