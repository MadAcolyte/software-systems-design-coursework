package phishing_simulation.com.phishing_simulation_system.service.campaign;

import phishing_simulation.com.phishing_simulation_system.domain.campaign.Campaign;
import phishing_simulation.com.phishing_simulation_system.domain.repository.OrganizationRepository;

import java.time.Instant;

/**
 * Task11/12 integration: persist one initial job per result using this existing scope/transaction.
 * Called only for the locked DRAFT -> ACTIVE transition, after all result locks are acquired.
 * A failure must propagate to roll back activation and jobs together. No provider calls here.
 * Implementations must enforce a database unique initial-job identity per result.
 */
@FunctionalInterface
public interface InitialJobHandoff {
    void create(OrganizationRepository.Scope scope, Campaign campaign, Instant now);
}
