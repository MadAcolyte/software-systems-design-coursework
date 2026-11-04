package phishing_simulation.com.phishing_simulation_system.domain.repository;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Trusted worker contract. All attributed access requires organization AND parent IDs.
 * Infrastructure mailbox ingestion/discovery deliberately lives outside this interface.
 */
public interface DurableWorkRepository {
    ReplyContext replyContext(Scope scope, String inboundId);

    Optional<Job> job(Scope scope, String id);

    List<Job> jobs(Scope scope);

    List<Input> inputs(Scope scope);

    Input accept(Scope scope, String mailboxId, String gmailId);

    Input commitInput(Scope scope, String inboundId, Instant now);

    Optional<Input> claimInput(Scope scope, String inboundId, Instant now, Duration lease);

    Optional<Input> claimReply(Scope scope, String inboundId, Instant now, Duration lease, String model);

    List<Attempt> attempts(Scope scope);

    List<TechnicalEvent> technicalEvents(Scope scope);

    Optional<Job> completeReply(Scope scope, String inboundId, String token,
                                phishing_simulation.com.phishing_simulation_system.ai.AiAttempt attempt, Instant now);

    /**
     * Persists candidate/review on every attempt. Approved content and reply job commit atomically.
     */
    Optional<Job> completeAi(Scope scope, String inboundId, String token, String candidate,
                             String review, boolean approved, String error, Instant now);

    Job prepare(Scope scope, String jobId, String subject, String body, String references, Instant now);

    MailContext mailContext(Scope scope, String jobId);

    Job prepareMail(Scope scope, String jobId, String subject, String body,
                    phishing_simulation.com.phishing_simulation_system.service.messaging.GmailSender.Request request, Instant now);

    Optional<Claim> claim(Scope scope, String jobId, Instant now, Duration lease);

    void failPending(Scope scope, String jobId, String error, Instant now);

    void confirm(Claim claim, String mailboxId, String gmailId, String threadId, Instant now);

    void confirmMail(Claim claim, phishing_simulation.com.phishing_simulation_system.service.messaging.GmailSender.Receipt receipt, Instant now);

    void failClaim(Claim claim, String error, Instant now);

    int sentAiReplyCount(Scope scope);

    void uncertain(Claim claim, String error, Instant now);

    int recover(Scope scope, Instant now);

    enum Delivery {PENDING, SENDING, SENT, FAILED, UNCERTAIN}

    enum Stage {ACCEPTED, INPUT_COMMITTED, VALIDATED}

    enum Processing {ELIGIBLE, PAUSED, EXPIRED, CANCELLED, TERMINAL, UNSENT, INACTIVE}

    record Scope(long organizationId, long campaignId, long simulationId) {
        public Scope {
            if (organizationId <= 0 || campaignId <= 0 || simulationId <= 0)
                throw new IllegalArgumentException("IDs required");
        }
    }

    record Job(String id, Scope scope, String inboundId, String recipient, String scenario, String persona,
               String subject, String body, String renderedSubject, String renderedBody, String messageId,
               String references, String mailboxId, String gmailId, String threadId, Delivery state,
               int attempts, String claimToken, Instant leaseUntil, Instant createdAt, Instant validatedAt,
               Instant sentAt, String error, String observedMessageId, String requestMailboxId,
               String sendThreadId, String inReplyTo, String mimeBase64, boolean reviewRequired) {
    }

    record MailContext(String trackingToken, String mailboxId, String threadId, String inReplyTo, String references) {
    }

    record Input(String id, Scope scope, String content, Stage stage, Long chatMessageId,
                 String claimToken, Instant leaseUntil, int attempts, Processing processing,
                 Long sequence, String participant, Instant emailDate, Instant receivedAt, Instant registeredAt,
                 String aiStatus) {
    }

    record Turn(String inboundId, boolean employee, String content) {
    }

    /**
     * Immutable snapshots and history through this exact input, never a mutable template or last-message lookup.
     */
    record ReplyContext(String inboundId, String participant, String scenario, String persona,
                        String subject, String initialMessage, List<Turn> history) {
        public ReplyContext {
            history = List.copyOf(history);
        }
    }

    record Claim(String jobId, String token, Job job) {
    }

    record Attempt(String inboundId, int number,
                   phishing_simulation.com.phishing_simulation_system.ai.AiAttempt evidence,
                   String status) {
    }

    record TechnicalEvent(long sequence, Instant at, String state, String reference, String reason) {
    }
}
