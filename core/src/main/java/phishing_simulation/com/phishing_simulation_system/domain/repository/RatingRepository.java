package phishing_simulation.com.phishing_simulation_system.domain.repository;

import phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignResult;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.PhishingTemplate;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.Rating;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;

import java.util.List;
import java.util.Optional;

public interface RatingRepository extends CrudRepository<Rating> {
    // Retained as a domain operation for integrations that are not wired into the UI yet.
    @SuppressWarnings("unused")
    Optional<Rating> findBySimulation(CampaignResult simulation);

    Optional<Rating> findByReviewerAndTemplate(User reviewer, PhishingTemplate template);

    List<Rating> findByTemplate(PhishingTemplate template);
}
