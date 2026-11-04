package phishing_simulation.com.phishing_simulation_system.api;

import java.time.Instant;

/**
 * Safely attributed evidence only; raw shared-mailbox MIME is operational data.
 */
public record ReportReview(String id, long simulationId, String reporter, String embeddedMessageId,
                           String outboundId, String reason, Instant registeredAt, Long eventId) {
}
