package com.dev.backend.persuasion;

import com.dev.backend.ai.AiReplyGenerator;
import com.dev.backend.ai.AiReplyValidator;
import com.dev.backend.ai.PersuasionContext;
import com.dev.backend.ai.ReplyVerdict;
import com.dev.backend.campaign.CampaignResult;
import com.dev.backend.campaign.CampaignStatus;
import com.dev.backend.email.IncomingEmail;
import com.dev.backend.email.OutgoingEmail;
import com.dev.backend.email.SentMessage;
import com.dev.backend.gmail.GmailSender;
import com.dev.backend.gmail.GmailThreadReader;
import com.dev.backend.repository.CampaignResultRepo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Polls the mailbox threads of active campaigns for recipient replies and answers each new one with an
 * AI persuasion message that passed validation. It owns the sequence; the transactional recording belongs
 * to {@link PersuasionReplyService} and the external calls (reading, generating, validating, sending) run
 * outside any transaction. A failure on one result or one message is logged and never stops the rest.
 */
@Component
public class IncomingReplyWorker {
    private static final Logger log = LoggerFactory.getLogger(IncomingReplyWorker.class);

    private final CampaignResultRepo results;
    private final GmailThreadReader threadReader;
    private final PersuasionReplyService persuasion;
    private final AiReplyGenerator aiReplyGenerator;
    private final AiReplyValidator aiReplyValidator;
    private final GmailSender gmailSender;
    private final PersuasionProperties properties;

    public IncomingReplyWorker(CampaignResultRepo results, GmailThreadReader threadReader,
                               PersuasionReplyService persuasion, AiReplyGenerator aiReplyGenerator,
                               AiReplyValidator aiReplyValidator, GmailSender gmailSender,
                               PersuasionProperties properties) {
        this.results = results;
        this.threadReader = threadReader;
        this.persuasion = persuasion;
        this.aiReplyGenerator = aiReplyGenerator;
        this.aiReplyValidator = aiReplyValidator;
        this.gmailSender = gmailSender;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${persuasion.poll-interval-ms:30000}")
    public void pollForReplies() {
        for (CampaignResult result : results.findAllByCampaign_StatusAndGmailThreadIdNotNull(CampaignStatus.ACTIVE)) {
            try {
                processThread(result);
            } catch (RuntimeException exception) {
                // Reader and provider messages are already sanitized; keep the poll running.
                log.warn("Reply polling for result {} failed: {}", result.getId(), exception.getMessage());
            }
        }
    }

    private void processThread(CampaignResult result) {
        long organizationId = result.getCampaign().getOrganization().getId();
        List<IncomingEmail> messages = threadReader.readThread(organizationId, result.getGmailThreadId());
        for (IncomingEmail message : messages) {
            if (isReplyFromTarget(message, result)) {
                answerSafely(result.getId(), message);
            }
        }
    }

    private void answerSafely(Long resultId, IncomingEmail inbound) {
        try {
            answer(resultId, inbound);
        } catch (RuntimeException exception) {
            log.warn("AI reply for result {} failed: {}", resultId, exception.getMessage());
        }
    }

    private void answer(Long resultId, IncomingEmail inbound) {
        PreparedReply prepared = persuasion.recordReplyAndPrepare(resultId, inbound).orElse(null);
        if (prepared == null) {
            return;
        }
        Optional<String> replyText = composeApprovedReply(resultId, prepared.context());
        if (replyText.isEmpty()) {
            return;
        }
        SentMessage sent = gmailSender.send(prepared.organizationId(), replyEmail(prepared, replyText.get()));
        persuasion.recordAiReply(prepared.conversationId(), sent.messageId(), replyText.get());
    }

    /**
     * Generates replies until one is approved or the attempts run out. A failing review throws and so
     * stops the round: an unreviewed reply is never sent.
     */
    private Optional<String> composeApprovedReply(Long resultId, PersuasionContext context) {
        for (int attempt = 1; attempt <= properties.getMaxGenerationAttempts(); attempt++) {
            String reply = aiReplyGenerator.composeReply(context);
            ReplyVerdict verdict = aiReplyValidator.validate(context, reply);
            if (verdict.approved()) {
                return Optional.of(reply);
            }
            log.info("AI reply for result {} rejected on attempt {}: {}", resultId, attempt, verdict.reason());
        }
        log.warn("No AI reply for result {} passed validation; the message stays unanswered", resultId);
        return Optional.empty();
    }

    private static boolean isReplyFromTarget(IncomingEmail message, CampaignResult result) {
        return message.rfcMessageId() != null
                && message.fromEmail() != null
                && message.fromEmail().equalsIgnoreCase(result.getRecipientEmail());
    }

    private static OutgoingEmail replyEmail(PreparedReply prepared, String replyText) {
        return new OutgoingEmail(prepared.sender(), prepared.recipient(),
                replySubject(prepared.subject()), htmlBody(replyText),
                prepared.threadId(), prepared.inReplyToMessageId());
    }

    private static String replySubject(String subject) {
        if (subject == null || subject.isBlank()) {
            return "Re:";
        }
        return subject.regionMatches(true, 0, "re:", 0, 3) ? subject : "Re: " + subject;
    }

    private static String htmlBody(String text) {
        String escaped = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        return "<p>" + escaped.replace("\n", "<br>") + "</p>";
    }
}
