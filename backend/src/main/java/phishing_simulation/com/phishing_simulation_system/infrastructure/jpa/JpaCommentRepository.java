package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.domain.campaign.PhishingTemplate;
import phishing_simulation.com.phishing_simulation_system.domain.communication.Comment;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.repository.CommentRepository;

import java.util.List;

public final class JpaCommentRepository extends JpaEntityStore<Comment> implements CommentRepository {
    public JpaCommentRepository(JpaUnitOfWork work) {
        super(work, Comment.class);
    }

    @Override
    public List<Comment> findAll() {
        return work.read(manager -> manager.createQuery(
                "select distinct c from Comment c join fetch c.author " +
                        "left join fetch c.targetTemplate left join fetch c.targetProfile " +
                        "left join fetch c.replies r left join fetch r.author order by c.createdAt desc",
                Comment.class).getResultList());
    }

    @Override
    public List<Comment> findRootsForTemplate(PhishingTemplate template) {
        return work.read(manager -> manager.createQuery(
                        "select c from Comment c join fetch c.author " +
                                "where c.parentComment is null and c.targetTemplate = :template order by c.createdAt",
                        Comment.class)
                .setParameter("template", template).getResultList());
    }

    @Override
    public List<Comment> findRootsForProfile(User profile) {
        return work.read(manager -> manager.createQuery(
                        "select c from Comment c join fetch c.author " +
                                "where c.parentComment is null and c.targetProfile = :profile order by c.createdAt",
                        Comment.class)
                .setParameter("profile", profile).getResultList());
    }
}
