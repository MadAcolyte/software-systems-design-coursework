package phishing_simulation.com.phishing_simulation_system.backend.scheduling;

import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.Scope;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.ScheduledWorkStore;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;

/**
 * Two independent lanes keep expiry running while an AI/provider call waits.
 */
public final class PendingWorkScheduler implements AutoCloseable {
    private final ScheduledWorkStore store;
    private final DurableWorkRepository jobs;
    private final Clock clock;
    private final int batch;
    private final BiFunction<Scope, String, Boolean> send, reply;
    // Separate monitor: never hold the expiry monitor while a provider is running.
    private final Object workMonitor = new Object();
    private long expiryCursor, workCursor;
    private ScheduledExecutorService executor;
    private volatile Status expiryStatus = new Status(null, 0, null), workStatus = new Status(null, 0, null);

    public PendingWorkScheduler(ScheduledWorkStore store, DurableWorkRepository jobs, Clock clock, int batch,
                                BiFunction<Scope, String, Boolean> send, BiFunction<Scope, String, Boolean> reply) {
        this.store = Objects.requireNonNull(store);
        this.jobs = Objects.requireNonNull(jobs);
        this.clock = Objects.requireNonNull(clock);
        if (batch < 1 || batch > 100) throw new IllegalArgumentException("Batch must be 1..100");
        this.batch = batch;
        this.send = send;
        this.reply = reply;
    }

    public Status expiryStatus() {
        return expiryStatus;
    }

    public Status workStatus() {
        return workStatus;
    }

    public synchronized void tickExpiry() {
        store.requireOutsideTransaction();
        var now = clock.instant();
        int visited = 0;
        boolean failed = false;
        var scopes = store.discover(expiryCursor, batch, now, true);
        for (var scope : scopes) {
            expiryCursor = scope.simulationId();
            visited++;
            try {
                store.expire(scope, clock.instant());
            } catch (RuntimeException failure) {
                failed = true;
            }
        }
        if (scopes.size() < batch) expiryCursor = 0;
        store.completeExpired(clock.instant(), batch);
        expiryStatus = new Status(now, visited, failed ? "EXPIRY_FAILED" : null);
    }

    public void tickWork() {
        synchronized (workMonitor) {
            store.requireOutsideTransaction();
            var now = clock.instant();
            int visited = 0;
            boolean failed = false;
            var scopes = store.discover(workCursor, batch, now, false);
            for (var scope : scopes) {
                workCursor = scope.simulationId();
                visited++;
                try {
                    jobs.recover(scope, clock.instant());
                    store.next(scope).ifPresent(item -> {
                        if (item.jobId() != null && send != null) send.apply(scope, item.jobId());
                        else if (item.inputId() != null && reply != null) reply.apply(scope, item.inputId());
                    });
                } catch (RuntimeException failure) {
                    failed = true;
                }
            }
            if (scopes.size() < batch) workCursor = 0;
            workStatus = new Status(now, visited, failed ? "WORK_FAILED" : null);
        }
    }

    public synchronized void start() {
        if (executor != null) return;
        executor = Executors.newScheduledThreadPool(2, r -> {
            var t = new Thread(r, "mvp-pending-work");
            t.setDaemon(true);
            return t;
        });
        executor.scheduleWithFixedDelay(() -> safe(true), 0, 1, TimeUnit.SECONDS);
        executor.scheduleWithFixedDelay(() -> safe(false), 0, 1, TimeUnit.SECONDS);
    }

    private void safe(boolean expiry) {
        try {
            if (expiry) tickExpiry();
            else tickWork();
        } catch (RuntimeException failure) {
            var status = new Status(clock.instant(), 0, expiry ? "EXPIRY_FAILED" : "WORK_FAILED");
            if (expiry) expiryStatus = status;
            else workStatus = status;
        }
    }

    @Override
    public synchronized void close() {
        if (executor != null) executor.shutdownNow();
    }

    public record Status(Instant lastTick, int visited, String failure) {
    }
}
