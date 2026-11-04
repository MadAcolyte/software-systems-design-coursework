package phishing_simulation.com.phishing_simulation_system.domain.communication;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;

// Hibernate creates these columns; the runtime database is selected through environment settings.
@SuppressWarnings("JpaDataSourceORMInspection")
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChatMessage {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Version
    // Hibernate reads and updates the optimistic-lock version through field access.
    @SuppressWarnings("unused")
    private long version;
    @Lob
    @Column(nullable = false)
    private String content;
    @Column(nullable = false, updatable = false)
    // Legacy authored/received time, NOT a provider delivery receipt. Durable AI drafts
    // live in AiAttempt/OutboundJob; confirmed email delivery is OutboundJob.sent_at.
    private Instant sentAt;
    private Instant readAt;
    private boolean edited;
    private boolean aiSender;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "conversation_id", nullable = false)
    private Conversation conversation;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sender_id")
    private User sender;

    // Created by Conversation to keep the relationship consistent.
    ChatMessage(Conversation conversation, User sender, boolean aiSender, String content, Instant sentAt) {
        this.conversation = Objects.requireNonNull(conversation);
        if (aiSender != (sender == null)
                || aiSender && conversation.getType() != ConversationType.SIMULATION) {
            throw new IllegalArgumentException("Only an AI simulation message may omit its sender");
        }
        this.content = requireContent(content);
        this.sender = sender;
        this.aiSender = aiSender;
        this.sentAt = Objects.requireNonNull(sentAt);
    }

    // Retained as a domain operation for integrations that are not wired into the UI yet.
    @SuppressWarnings("unused")
    public void markAsRead(Instant time) {
        Objects.requireNonNull(time);
        if (time.isBefore(sentAt)) {
            throw new IllegalArgumentException("Read time precedes send time");
        }
        if (readAt == null) {
            readAt = time;
        }
    }

    // Retained as a domain operation for integrations that are not wired into the UI yet.
    @SuppressWarnings("unused")
    public void editContent(String newContent) {
        this.content = requireContent(newContent);
        this.edited = true;
    }

    private static String requireContent(String content) {
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("Message content is required");
        }
        return content;
    }
}
