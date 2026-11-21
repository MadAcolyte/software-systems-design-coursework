package com.dev.backend.conversation;

import com.dev.backend.ai.ReplyRole;
import com.dev.backend.campaign.CampaignResult;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import lombok.Getter;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * One persuasion thread for a participant who replied instead of clicking. Owns the ordered turns
 * and the rule for how many times the AI persona may still answer. Authorization and transactions
 * belong to the application layer; the reply cap value is supplied by configuration.
 */
@Entity
@Table(name = "reply_conversations",
        uniqueConstraints = @UniqueConstraint(name = "uq_reply_conversation_result", columnNames = "result_id"))
@Getter
public class ReplyConversation {
    @Id
    @GeneratedValue
    private Long id;
    @Version
    private long version;
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "result_id", nullable = false, updatable = false, unique = true)
    private CampaignResult result;
    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "conversation_id")
    @OrderColumn(name = "turn_order")
    private List<ConversationTurn> turns = new ArrayList<>();

    protected ReplyConversation() {
    }

    public ReplyConversation(CampaignResult result) {
        this.result = Objects.requireNonNull(result, "Result is required");
    }

    public List<ConversationTurn> getTurns() {
        return List.copyOf(turns);
    }

    /** True when this incoming message was already recorded, so a repeated poll is ignored. */
    public boolean hasRecorded(String gmailMessageId) {
        Objects.requireNonNull(gmailMessageId, "Gmail message ID is required");
        return turns.stream().anyMatch(turn -> gmailMessageId.equals(turn.getGmailMessageId()));
    }

    /** Appends the recipient's incoming reply. */
    public void recordTargetMessage(String gmailMessageId, String text, Instant at) {
        turns.add(ConversationTurn.fromTarget(gmailMessageId, text, at));
    }

    /** Appends the reply the AI composed and we sent back. */
    public void recordAiReply(String gmailMessageId, String text, Instant at) {
        turns.add(ConversationTurn.fromAi(gmailMessageId, text, at));
    }

    public int aiReplyCount() {
        return (int) turns.stream().filter(turn -> turn.getRole() == ReplyRole.FROM_AI).count();
    }

    /** The persona may answer again only while it is under the configured reply cap. */
    public boolean canReplyAgain(int maxAiReplies) {
        return aiReplyCount() < maxAiReplies;
    }
}
