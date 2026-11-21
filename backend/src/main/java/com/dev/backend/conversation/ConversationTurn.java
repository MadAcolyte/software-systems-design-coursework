package com.dev.backend.conversation;

import com.dev.backend.ai.ReplyRole;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import lombok.Getter;

import java.time.Instant;
import java.util.Objects;

/**
 * One message in a {@link ReplyConversation}: who wrote it, its text, and when.
 * Turns are created only through {@link ReplyConversation}, which is the aggregate root.
 */
@Entity
@Table(name = "conversation_turns")
@Getter
public class ConversationTurn {
    @Id
    @GeneratedValue
    private Long id;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ReplyRole role;
    @Lob
    @Column(nullable = false)
    private String text;
    // The target turn's RFC Message-ID (for threading and dedupe), or our sent id for an AI turn.
    private String gmailMessageId;
    @Column(nullable = false)
    private Instant createdAt;

    protected ConversationTurn() {
    }

    private ConversationTurn(ReplyRole role, String gmailMessageId, String text, Instant createdAt) {
        this.role = Objects.requireNonNull(role, "Role is required");
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Turn text is required");
        }
        this.text = text;
        this.gmailMessageId = gmailMessageId;
        this.createdAt = Objects.requireNonNull(createdAt, "Creation time is required");
    }

    static ConversationTurn fromTarget(String gmailMessageId, String text, Instant createdAt) {
        return new ConversationTurn(ReplyRole.FROM_TARGET, gmailMessageId, text, createdAt);
    }

    static ConversationTurn fromAi(String gmailMessageId, String text, Instant createdAt) {
        return new ConversationTurn(ReplyRole.FROM_AI, gmailMessageId, text, createdAt);
    }
}
