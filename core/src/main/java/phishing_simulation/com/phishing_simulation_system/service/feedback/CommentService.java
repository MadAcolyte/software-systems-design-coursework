package phishing_simulation.com.phishing_simulation_system.service.feedback;

import phishing_simulation.com.phishing_simulation_system.domain.campaign.PhishingTemplate;
import phishing_simulation.com.phishing_simulation_system.domain.communication.Comment;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.repository.CommentRepository;

import java.time.Clock;
import java.util.List;
import java.util.Objects;

// Integration entry points retained until the corresponding UI or provider is connected.
@SuppressWarnings("unused")
public class CommentService {
    private final CommentRepository repository;
    private final Clock clock;

    public CommentService(CommentRepository repository, Clock clock) {
        this.repository = Objects.requireNonNull(repository, "Comment repository is required");
        this.clock = Objects.requireNonNull(clock, "Clock is required");
    }

    private static Comment rootOf(Comment comment) {
        while (!comment.isRootComment()) {
            comment = comment.getParentComment();
        }
        return comment;
    }

    public Comment commentOnTemplate(User author, PhishingTemplate template, String text) {
        Comment comment = new Comment(author, template, text, clock.instant());
        repository.save(comment);
        return comment;
    }

    public Comment commentOnProfile(User author, User profile, String text) {
        Comment comment = new Comment(author, profile, text, clock.instant());
        repository.save(comment);
        return comment;
    }

    public Comment replyTo(Comment parent, User author, String text) {
        Objects.requireNonNull(parent, "Parent comment is required");
        Comment reply = parent.getTargetTemplate() != null
                ? new Comment(author, parent.getTargetTemplate(), text, clock.instant())
                : new Comment(author, parent.getTargetProfile(), text, clock.instant());
        parent.addReply(reply);
        repository.save(rootOf(parent));
        return reply;
    }

    public void edit(Comment comment, User editor, String text) {
        Objects.requireNonNull(comment, "Comment is required");
        if (!comment.getAuthor().sameIdentityAs(editor)) {
            throw new IllegalArgumentException("Only the author can edit a comment");
        }
        comment.editText(text);
        repository.save(rootOf(comment));
    }

    public List<Comment> findRootsForTemplate(PhishingTemplate template) {
        return repository.findRootsForTemplate(Objects.requireNonNull(template, "Template is required"));
    }

    public List<Comment> findRootsForProfile(User profile) {
        return repository.findRootsForProfile(Objects.requireNonNull(profile, "Profile is required"));
    }
}
