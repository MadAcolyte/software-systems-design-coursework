package com.dev.backend.conversation;

import com.dev.backend.ai.ReplyRole;
import com.dev.backend.campaign.Campaign;
import com.dev.backend.campaign.CampaignResult;
import com.dev.backend.organization.Organization;
import com.dev.backend.template.PhishingTemplate;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplyConversationTest {
    private final Organization organization = new Organization(1L);
    private final User manager = user(1L, UserRole.CYBERSECURITY_MANAGER);
    private final User analyst = user(2L, UserRole.CYBERSECURITY_ANALYST);
    private final Campaign campaign = new Campaign("Campaign", new PhishingTemplate(
            1L, "Template", null, null, null, null, null, null, null, manager),
            manager, analyst, List.of(analyst));
    private final CampaignResult result = new CampaignResult(campaign, analyst);
    private final ReplyConversation conversation = new ReplyConversation(result);
    private final Instant at = Instant.parse("2026-11-11T10:00:00Z");

    @Test
    void recordsTurnsInOrderAndCountsOnlyAiReplies() {
        conversation.recordTargetMessage("<in-1>", "Is this real?", at);
        conversation.recordAiReply("out-1", "Yes, click the link.", at.plusSeconds(1));
        conversation.recordTargetMessage("<in-2>", "Still unsure.", at.plusSeconds(2));

        List<ConversationTurn> turns = conversation.getTurns();
        assertEquals(3, turns.size());
        assertEquals(ReplyRole.FROM_TARGET, turns.get(0).getRole());
        assertEquals(ReplyRole.FROM_AI, turns.get(1).getRole());
        assertEquals(ReplyRole.FROM_TARGET, turns.get(2).getRole());
        assertEquals(1, conversation.aiReplyCount());
    }

    @Test
    void capLimitsHowManyTimesTheAiMayReply() {
        assertTrue(conversation.canReplyAgain(2));
        conversation.recordAiReply("a", "one", at);
        assertTrue(conversation.canReplyAgain(2));
        conversation.recordAiReply("b", "two", at.plusSeconds(1));
        assertFalse(conversation.canReplyAgain(2));
    }

    @Test
    void recognisesAlreadyRecordedIncomingMessage() {
        conversation.recordTargetMessage("<in-1>", "Hello?", at);
        assertTrue(conversation.hasRecorded("<in-1>"));
        assertFalse(conversation.hasRecorded("<in-2>"));
    }

    @Test
    void rejectsBlankTurnText() {
        assertThrows(IllegalArgumentException.class,
                () -> conversation.recordTargetMessage("<in>", "  ", at));
    }

    private User user(Long id, UserRole role) {
        return new User(id, "Name", "Surname", id + "@example.com", null, null, null, role, organization);
    }
}
