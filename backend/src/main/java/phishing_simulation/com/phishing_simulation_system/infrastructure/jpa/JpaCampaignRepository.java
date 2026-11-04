package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.domain.campaign.Campaign;
import phishing_simulation.com.phishing_simulation_system.domain.repository.CampaignRepository;

import java.util.List;

public final class JpaCampaignRepository extends JpaEntityStore<Campaign> implements CampaignRepository {
    @Override
    public phishing_simulation.com.phishing_simulation_system.domain.repository.OrganizationRepository organizationRepository() {
        return new JpaOrganizationRepository(work);
    }

    public JpaCampaignRepository(JpaUnitOfWork work) {
        super(work, Campaign.class);
    }

    @Override
    public List<Campaign> findAll() {
        return work.read(manager -> manager.createQuery(
                "select distinct c from Campaign c join fetch c.template join fetch c.manager " +
                        "join fetch c.analyst left join fetch c.targets r left join fetch r.targetEmployee",
                Campaign.class).getResultList());
    }
}
