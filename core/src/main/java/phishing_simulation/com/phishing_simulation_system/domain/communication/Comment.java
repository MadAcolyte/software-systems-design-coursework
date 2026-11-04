package phishing_simulation.com.phishing_simulation_system.domain.communication;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.PhishingTemplate;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

// Hibernate creates these columns; the runtime database is selected through environment settings.
@SuppressWarnings("JpaDataSourceORMInspection")
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Comment {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Version
    // Hibernate reads and updates the optimistic-lock version through field access.
    @SuppressWarnings("unused")
    private long version;
    @Lob
    @Column(nullable = false)
    private String text;
    @Column(nullable = false, updatable = false)
    private Instant createdAt;
    private boolean edited;
    @Enumerated(EnumType.STRING)
    private ModerationStatus moderationStatus = ModerationStatus.PENDING;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "author_id", nullable = false)
    private User author;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "template_id")
    private PhishingTemplate targetTemplate;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "profile_id")
    private User targetProfile;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_id")
    private Comment parentComment;
    @OneToMany(mappedBy = "parentComment", cascade = {CascadeType.PERSIST, CascadeType.MERGE})
    @OrderBy("createdAt ASC, id ASC")
    private final List<Comment> replies = new ArrayList<>();

    public Comment(User author, PhishingTemplate template, String text, Instant createdAt) {
        this(author, text, createdAt);
        this.targetTemplate = Objects.requireNonNull(template, "Template is required");
    }

    public Comment(User author, User profile, String text, Instant createdAt) {
        this(author, text, createdAt);
        this.targetProfile = Objects.requireNonNull(profile, "Profile is required");
    }

    private Comment(User author, String text, Instant createdAt) {
        this.author = Objects.requireNonNull(author, "Author is required");
        this.text = requireText(text);
        this.createdAt = Objects.requireNonNull(createdAt, "Creation time is required");
    }

    public List<Comment> getReplies() { return Collections.unmodifiableList(replies); }

    public void addReply(Comment reply) {
        Objects.requireNonNull(reply, "Reply is required");
        for (Comment ancestor = this; ancestor != null; ancestor = ancestor.getParentComment()) {
            if (ancestor.sameIdentityAs(reply)) {
                throw new IllegalArgumentException("Replies cannot create a cycle");
            }
        }
        if (!hasSameTarget(reply) || reply.getCreatedAt().isBefore(createdAt)) {
            throw new IllegalArgumentException("Reply must have the same target and cannot predate its parent");
        }
        if (reply.getParentComment() != null) {
            if (sameIdentityAs(reply.getParentComment())) { return; }
            throw new IllegalStateException("A reply cannot be reparented");
        }
        reply.attachTo(this);
        replies.add(reply);
    }

    // Non-private so a persistence proxy can forward the mutation to its managed entity.
    protected void attachTo(Comment parent) {
        if (parentComment != null) {
            throw new IllegalStateException("A reply already has a parent");
        }
        parentComment = Objects.requireNonNull(parent);
    }

    public void editText(String text) {
        this.text = requireText(text);
        edited = true;
    }

    public ModerationStatus getModerationStatus() {
        return moderationStatus == null ? ModerationStatus.PENDING : moderationStatus;
    }

    public void approve() { moderationStatus = ModerationStatus.APPROVED; }

    public void hide() { moderationStatus = ModerationStatus.HIDDEN; }

    /** Removes submitted text while preserving the conversation and its replies. */
    public void redact() {
        text = "[deleted]";
        edited = true;
        moderationStatus = ModerationStatus.HIDDEN;
    }

    public boolean isRootComment() { return parentComment == null; }

    private boolean hasSameTarget(Comment other) {
        return targetTemplate != null
                ? targetTemplate.sameIdentityAs(other.getTargetTemplate()) && other.getTargetProfile() == null
                : targetProfile.sameIdentityAs(other.getTargetProfile()) && other.getTargetTemplate() == null;
    }

    private boolean sameIdentityAs(Comment other) {
        return other != null && (this == other || getId() != null && getId().equals(other.getId()));
    }

    private static String requireText(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Comment text is required");
        }
        return text;
    }
}
