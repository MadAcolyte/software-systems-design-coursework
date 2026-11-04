package phishing_simulation.com.phishing_simulation_system.domain.repository;

import phishing_simulation.com.phishing_simulation_system.domain.campaign.Campaign;

/** Deferred legacy CRUD. Tenant services use OrganizationRepository exclusively. */
public interface CampaignRepository extends CrudRepository<Campaign> {
    default OrganizationRepository organizationRepository() {
        throw new UnsupportedOperationException("Scoped persistence is required");
    }
}
