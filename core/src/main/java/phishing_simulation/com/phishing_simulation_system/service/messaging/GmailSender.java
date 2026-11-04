package phishing_simulation.com.phishing_simulation_system.service.messaging;

/**
 * Receipt-bearing provider boundary for the durable MVP. No SMTP fallback.
 */
public interface GmailSender extends EmailSender {
    /**
     * The legacy send path cannot prove Gmail acceptance or preserve durable identifiers.
     */
    @Override
    default void send(String recipient, String subject, String htmlBody) {
        throw new UnsupportedOperationException("Gmail requires a persisted MIME request");
    }

    Receipt send(Request request) throws Failure;

    enum FailureKind {CONFIRMED_FAILURE, UNCERTAIN}

    record Request(String mailboxId, String recipient, String mimeBase64, String messageId,
                   String threadId, String inReplyTo, String references) {
    }

    /**
     * observedMessageId may be absent when acceptance is known but metadata retrieval failed.
     */
    record Receipt(String mailboxId, String gmailId, String threadId, String observedMessageId) {
    }

    final class Failure extends Exception {
        private final FailureKind kind;

        public Failure(FailureKind kind, String safeMessage) {
            super(safeMessage);
            this.kind = kind;
        }

        public FailureKind kind() {
            return kind;
        }
    }
}
