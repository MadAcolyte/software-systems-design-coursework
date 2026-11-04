package phishing_simulation.com.phishing_simulation_system.api;

import java.time.Instant;
import java.util.List;

/**
 * Safe scalar projections for the MVP results API. Provider diagnostics are never copied verbatim.
 */
public final class ResultHistory {
    private ResultHistory() {
    }

    public record Execution(String subject, String scenario, String persona, boolean snapshot,
                            long pending, long sending, boolean canStart, boolean canPause,
                            boolean canResume, boolean canComplete) {
    }

    public record Page<T>(List<T> items, boolean truncated) {
        public Page {
            items = List.copyOf(items);
        }
    }

    public record Summary(long targeted, long confirmedSent, long undetermined, long failed,
                          long successfulDetection, long noResponse, long cancelled,
                          long deliveryFailed, long deliveryUncertain, long aiFailed) {
    }

    public record RetryEligibility(boolean eligible, String reason) {
    }

    public record Message(String id, String direction, String kind, String content, String state,
                          String provider, Instant receivedAt, Instant createdAt, Instant sentAt,
                          long eventSequence, String error) {
    }

    public record Event(long sequence, Instant registeredAt, String kind, String state, String reason) {
    }

    public record Work(String id, String kind, String state, int attempts, String error,
                       RetryEligibility retry, String reconciliationStatus, int reconciliations,
                       Instant reconciledAt) {
    }
}
