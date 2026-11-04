package phishing_simulation.com.phishing_simulation_system.backend.gmail;

import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.MailboxWorkStore;

import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

/**
 * Polls each configured mailbox independently. Provider calls never run in a DB transaction.
 */
public final class GmailInboundPoller implements AutoCloseable {
    private static final System.Logger LOG = System.getLogger(GmailInboundPoller.class.getName());
    private final MailboxWorkStore store;
    private final List<Mailbox> mailboxes;
    private final Clock clock;
    private final java.util.function.Consumer<String> afterPoll;
    private final ConcurrentMap<String, Boolean> running = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler;
    private final java.util.concurrent.atomic.AtomicBoolean started = new java.util.concurrent.atomic.AtomicBoolean();
    public GmailInboundPoller(MailboxWorkStore store, Collection<Mailbox> mailboxes, Clock clock) {
        this(store, mailboxes, clock, ignored -> {
        });
    }

    public GmailInboundPoller(MailboxWorkStore store, Collection<Mailbox> mailboxes, Clock clock,
                              java.util.function.Consumer<String> afterPoll) {
        this.store = Objects.requireNonNull(store);
        this.mailboxes = List.copyOf(mailboxes);
        this.clock = Objects.requireNonNull(clock);
        this.afterPoll = Objects.requireNonNull(afterPoll);
        if (this.mailboxes.isEmpty() || this.mailboxes.stream().map(m -> m.id().toLowerCase(Locale.ROOT)).distinct().count() != this.mailboxes.size())
            throw new IllegalArgumentException("Distinct configured mailboxes required");
        scheduler = Executors.newScheduledThreadPool(this.mailboxes.size(), Thread.ofPlatform().daemon().name("gmail-inbound-", 0).factory());
    }

    public void start() {
        if (!started.compareAndSet(false, true)) return;
        mailboxes.forEach(m -> scheduler.scheduleWithFixedDelay(() -> {
            try {
                pollIfFree(m);
            } catch (Exception failure) {
                LOG.log(System.Logger.Level.ERROR, "Gmail polling infrastructure unavailable");
            }
        }, 0, 5, TimeUnit.SECONDS));
    }

    @Override
    public void close() {
        scheduler.shutdownNow();
        try {
            if (!scheduler.awaitTermination(35, TimeUnit.SECONDS))
                LOG.log(System.Logger.Level.WARNING, "Gmail polling shutdown timed out");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Intended to be called by a five-second scheduler.
     */
    public void pollAll() {
        mailboxes.forEach(this::pollIfFree);
    }

    public void pollNow(String mailboxId) {
        mailboxes.stream().filter(m -> m.id().equals(mailboxId)).findFirst().ifPresent(this::pollIfFree);
    }

    private void pollIfFree(Mailbox mailbox) {
        store.requireOutsideTransaction();
        if (running.putIfAbsent(mailbox.id(), Boolean.TRUE) != null) return;
        try {
            poll(mailbox);
            afterPoll.accept(mailbox.id());
        } finally {
            running.remove(mailbox.id());
        }
    }

    private void poll(Mailbox mailbox) {
        Instant now = clock.instant();
        store.register(mailbox.id(), now);
        var current = store.status(mailbox.id());
        if (current.retryAt() != null && now.isBefore(current.retryAt())) return;
        try {
            var cursor = store.cursor(mailbox.id());
            boolean recovered = false;
            Set<String> visited = new HashSet<>();
            while (true) {
                if (!visited.add(cursor.value())) throw new IllegalStateException("Provider pagination cycled");
                GmailInboundTransport.Page page;
                try {
                    page = mailbox.transport().sync(cursor.value());
                } catch (ExpiredGmailCursorException expired) {
                    if (recovered) throw expired;
                    store.resetCursor(mailbox.id(), cursor.version(), clock.instant());
                    cursor = store.cursor(mailbox.id());
                    recovered = true;
                    continue;
                }
                if (page.nextCursor() == null || page.nextCursor().isBlank())
                    throw new IllegalStateException("Missing provider checkpoint");
                if (!page.complete() && Objects.equals(cursor.value(), page.nextCursor()))
                    throw new IllegalStateException("Provider pagination did not progress");
                Set<String> addresses = new HashSet<>();
                mailboxes.forEach(m -> addresses.add(m.id()));
                var received = page.messages().stream().map(m -> {
                    var input = GmailInboundParser.parse(addresses, m, clock.instant());
                    return store.isOutgoing(mailbox.id(), m.id(), input.messageId()) ? input.ignoredOutgoing() : input;
                }).toList();
                if (received.isEmpty() && Objects.equals(cursor.value(), page.nextCursor()) && page.complete()) break;
                store.checkpoint(mailbox.id(), cursor.version(), page.nextCursor(), received, clock.instant());
                cursor = store.cursor(mailbox.id());
                if (page.complete()) break;
            }
            store.healthy(mailbox.id(), clock.instant());
        } catch (Exception failure) {
            int attempt = Math.min(7, current.failures() + 1);
            long seconds = Math.min(300L, 5L << Math.min(6, attempt - 1));
            Instant failedAt = clock.instant();
            store.failed(mailbox.id(), failure.getClass().getSimpleName(), failedAt.plusSeconds(seconds), failedAt);
            LOG.log(System.Logger.Level.WARNING, "Gmail inbound poll failed; see restricted MailboxSyncState for retry status");
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
        }
    }

    public record Mailbox(String id, GmailInboundTransport transport) {
        public Mailbox {
            if (id == null || id.isBlank() || transport == null) throw new IllegalArgumentException("Mailbox required");
        }
    }
}
