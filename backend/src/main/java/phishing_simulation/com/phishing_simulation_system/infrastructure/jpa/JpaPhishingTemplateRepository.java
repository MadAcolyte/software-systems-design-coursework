package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.domain.campaign.PhishingTemplate;
import phishing_simulation.com.phishing_simulation_system.domain.repository.PhishingTemplateRepository;

import java.util.List;
import java.util.Optional;

public final class JpaPhishingTemplateRepository extends JpaEntityStore<PhishingTemplate>
        implements PhishingTemplateRepository {
    public JpaPhishingTemplateRepository(JpaUnitOfWork work) {
        super(work, PhishingTemplate.class);
    }

    @Override
    public Optional<PhishingTemplate> findById(long id) {
        return work.read(manager -> manager.createQuery(
                        "select t from PhishingTemplate t join fetch t.manager where t.id = :id", PhishingTemplate.class)
                .setParameter("id", id)
                .getResultStream().findFirst());
    }

    @Override
    public List<PhishingTemplate> findAll() {
        return work.read(manager -> manager.createQuery(
                "select t from PhishingTemplate t join fetch t.manager", PhishingTemplate.class).getResultList());
    }
}
