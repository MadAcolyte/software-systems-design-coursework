package com.dev.backend.persuasion;

import com.dev.backend.ai.PersuasionContext;
import com.dev.backend.ai.PersuasionTurn;
import com.dev.backend.campaign.CampaignResult;
import com.dev.backend.campaign.CampaignResultRepo;
import com.dev.backend.email.IncomingEmail;
import com.dev.backend.tracking.TrackingLinks;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Transactional steps of one persuasion round for a participant who replied. External calls (Gemini,
 * Gmail) are deliberately left to the worker so no database transaction is held during them.
 */
@Service
public class PersuasionReplyService {
    private final CampaignResultRepo results;
    private final ReplyConversationRepo conversations;
    private final AiSettingsService aiSettings;
    private final TrackingLinks trackingLinks;
    private final Clock clock;

    @Autowired
    public PersuasionReplyService(CampaignResultRepo results, ReplyConversationRepo conversations,
                                  AiSettingsService aiSettings, TrackingLinks trackingLinks) {
        this(results, conversations, aiSettings, trackingLinks, Clock.systemUTC());
    }

    PersuasionReplyService(CampaignResultRepo results, ReplyConversationRepo conversations,
                           AiSettingsService aiSettings, TrackingLinks trackingLinks, Clock clock) {
        this.results = results;
        this.conversations = conversations;
        this.aiSettings = aiSettings;
        this.trackingLinks = trackingLinks;
        this.clock = clock;
    }

    /**
     * Records the incoming reply and, unless it was already seen or the loop should stop, returns
     * what the worker needs to generate and send the next AI answer.
     * Returns empty when the message was already processed, had no text, the participant already has a
     * final outcome, the template has no training link, or the organization's reply cap has been reached.
     */
    @Transactional
    public Optional<PreparedReply> recordReplyAndPrepare(Long resultId, IncomingEmail inbound) {
        if (isBlank(inbound.text())) {
            return Optional.empty();
        }
        CampaignResult result = results.findById(resultId).orElseThrow();
        ReplyConversation conversation = conversations.findByResult_Id(resultId)
                .orElseGet(() -> conversations.save(new ReplyConversation(result)));

        if (inbound.rfcMessageId() != null && conversation.hasRecorded(inbound.rfcMessageId())) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        conversation.recordTargetMessage(inbound.rfcMessageId(), inbound.text(), now);
        result.recordReplied(now);

        String trainingLink = result.getTrackingToken() == null
                ? null
                : trackingLinks.linkForToken(result.getTrackingToken());
        long organizationId = result.getCampaign().getOrganization().getId();
        AiSettings settings = aiSettings.settingsFor(organizationId);
        // A participant who already clicked or reported has a final outcome: keep their message, stop the AI.
        if (result.hasFinalOutcome() || isBlank(trainingLink)
                || !conversation.canReplyAgain(settings.maxReplies())) {
            conversations.save(conversation);
            return Optional.empty();
        }

        PreparedReply prepared = new PreparedReply(
                organizationId,
                settings.maxGenerationAttempts(),
                result.getSenderEmail(),
                result.getRecipientEmail(),
                result.getEmailSubject(),
                inbound.threadId(),
                inbound.rfcMessageId(),
                conversation.getId(),
                buildContext(settings.geminiModel(), result, conversation, trainingLink));
        conversations.save(conversation);
        return Optional.of(prepared);
    }

    /** Stores the answer the worker generated and sent, so the next round sees the full history. */
    @Transactional
    public void recordAiReply(Long conversationId, String sentMessageId, String text) {
        ReplyConversation conversation = conversations.findById(conversationId).orElseThrow();
        conversation.recordAiReply(sentMessageId, text, clock.instant());
    }

    private static PersuasionContext buildContext(String model, CampaignResult result,
                                                  ReplyConversation conversation, String trainingLink) {
        return new PersuasionContext(
                model,
                result.getSenderEmail(),
                result.getEmailSubject(),
                result.getEmailBodyHtml(),
                trainingLink,
                history(conversation));
    }

    private static List<PersuasionTurn> history(ReplyConversation conversation) {
        return conversation.getTurns().stream()
                .map(turn -> new PersuasionTurn(turn.getRole(), turn.getText()))
                .toList();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
