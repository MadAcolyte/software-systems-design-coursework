package phishing_simulation.com.phishing_simulation_system.service.feedback;

import phishing_simulation.com.phishing_simulation_system.service.persistence.ApplicationPersistence;

import phishing_simulation.com.phishing_simulation_system.domain.communication.Comment;
import phishing_simulation.com.phishing_simulation_system.domain.communication.ModerationStatus;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.identity.UserRole;

import phishing_simulation.com.phishing_simulation_system.domain.repository.CommentRepository;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

public final class CommentModerationService {
    private final ApplicationPersistence work;
    private final CommentRepository comments;

    public CommentModerationService(ApplicationPersistence work, User engineer) {
        this.work = Objects.requireNonNull(work);
        this.comments = work.comments();
        Objects.requireNonNull(engineer);
        if (engineer.getUserRole() != UserRole.CYBERSECURITY_ENGINEER) {
            throw new IllegalArgumentException("A system engineer account is required.");
        }
    }

    public List<Comment> find(String search, ModerationStatus status) {
        String query = search == null ? "" : search.strip().toLowerCase(Locale.ROOT);
        return comments.findAll().stream()
                .filter(comment -> status == null || comment.getModerationStatus() == status)
                .filter(comment -> comment.getText().toLowerCase(Locale.ROOT).contains(query)
                        || comment.getAuthor().getFullName().toLowerCase(Locale.ROOT).contains(query))
                .toList();
    }

    public void approve(Comment comment) {
        change(comment, Comment::approve);
    }

    public void hide(Comment comment) {
        change(comment, Comment::hide);
    }

    public void redact(Comment comment) {
        change(comment, Comment::redact);
    }

    private void change(Comment comment, java.util.function.Consumer<Comment> action) {
        if (comment == null || comment.getId() == null) {
            throw new IllegalArgumentException("Select a comment.");
        }
        work.inTransaction(manager -> {
            Comment managed = manager.find(Comment.class, comment.getId());
            if (managed == null) {
                throw new IllegalArgumentException("Comment no longer exists.");
            }
            action.accept(managed);
            return null;
        });
    }
}
