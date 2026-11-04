package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignResult;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.PhishingTemplate;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.Rating;
import phishing_simulation.com.phishing_simulation_system.domain.repository.RatingRepository;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;

import java.util.List;
import java.util.Optional;

public final class JpaRatingRepository extends JpaEntityStore<Rating> implements RatingRepository {
    public JpaRatingRepository(JpaUnitOfWork work) {
        super(work, Rating.class);
    }

    @Override
    public Optional<Rating> findBySimulation(CampaignResult simulation) {
        return work.read(manager -> manager.createQuery(
                        "select r from Rating r where r.simulation = :simulation", Rating.class)
                .setParameter("simulation", simulation).getResultStream().findFirst());
    }

    @Override
    public Optional<Rating> findByReviewerAndTemplate(User reviewer, PhishingTemplate template) {
        return work.read(manager -> manager.createQuery(
                        "select r from Rating r where r.reviewer = :reviewer and r.template = :template",
                        Rating.class)
                .setParameter("reviewer", reviewer).setParameter("template", template)
                .getResultStream().findFirst());
    }

    @Override
    public List<Rating> findByTemplate(PhishingTemplate template) {
        return work.read(manager -> manager.createQuery(
                        "select r from Rating r join fetch r.reviewer where r.template = :template", Rating.class)
                .setParameter("template", template).getResultList());
    }
}
