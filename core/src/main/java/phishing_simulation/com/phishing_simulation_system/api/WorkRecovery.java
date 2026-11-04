package phishing_simulation.com.phishing_simulation_system.api;

import java.time.Instant;

public final class WorkRecovery {
    private WorkRecovery() {
    }

    public record Request(String reason) {
    }

    public record Retry(String id, long resultId, String kind, String workId, long actorId,
                        Instant requestedAt, String reason, String result) {
    }

    public record Status(String workId, String kind, String state, int attempts,
                         String reconciliationStatus, int reconciliationAttempts, Instant lastReconciledAt) {
    }
}
