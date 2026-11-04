package phishing_simulation.com.phishing_simulation_system.service.campaign;

import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import phishing_simulation.com.phishing_simulation_system.domain.repository.OrganizationRepository;

import java.time.Clock;
import java.util.Objects;

/**
 * Trusted ingestion boundary. Callers must first validate token/message attribution and report validity.
 * Organization and parent IDs come from that persisted attribution, never client-supplied tenant headers.
 * No provider calls or client/email timestamps belong in this transaction.
 */
public final class SimulationObservationService {
    private final OrganizationRepository repository;
    private final Clock clock;

    public SimulationObservationService(OrganizationRepository repository, Clock clock) {
        this.repository = Objects.requireNonNull(repository);
        this.clock = Objects.requireNonNull(clock);
    }

    public OrganizationRepository.EventView record(long organizationId, long campaignId, long resultId,
                                                   SimulationEventType type, String source, String deduplicationKey) {
        Objects.requireNonNull(type);
        SimulationEvent.validateSource(source, deduplicationKey);
        return repository.inTransaction(organizationId, scope -> {
            CampaignResult result = scope.lockResult(campaignId, resultId);
            // Capture registration time after waiting for locks so lock/sequence order is authoritative.
            var now = clock.instant();
            result.expire(now);
            CampaignResult.Decision decision = deduplicationKey != null
                    && scope.hasEvent(campaignId, resultId, type, source, deduplicationKey)
                    ? new CampaignResult.Decision(EventDisposition.IGNORED, EventReason.DUPLICATE)
                    : result.observe(type, now);
            return scope.appendEvent(result, now, type, decision.disposition(), decision.reason(), source, deduplicationKey);
        });
    }
}
