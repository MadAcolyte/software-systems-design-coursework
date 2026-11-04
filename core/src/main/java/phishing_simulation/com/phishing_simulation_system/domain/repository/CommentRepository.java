package phishing_simulation.com.phishing_simulation_system.domain.repository;

import phishing_simulation.com.phishing_simulation_system.domain.campaign.PhishingTemplate;
import phishing_simulation.com.phishing_simulation_system.domain.communication.Comment;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;

import java.util.List;

public interface CommentRepository extends CrudRepository<Comment> {
    /** Saves a root comment together with its replies. */
    List<Comment> findRootsForTemplate(PhishingTemplate template);

    List<Comment> findRootsForProfile(User profile);
}
