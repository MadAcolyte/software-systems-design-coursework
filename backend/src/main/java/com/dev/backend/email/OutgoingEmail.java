package com.dev.backend.email;

/**
 * One HTML email exactly as it will be sent; the sender validates it before any provider call.
 * {@code threadId} and {@code inReplyToMessageId} are set only when the email continues an existing
 * thread (an AI reply to a suspicious recipient); both are null for an email that starts a new thread.
 */
public record OutgoingEmail(String sender, String recipient, String subject, String bodyHtml,
                            String threadId, String inReplyToMessageId) {

    /** A fresh email that opens a new thread. */
    public OutgoingEmail(String sender, String recipient, String subject, String bodyHtml) {
        this(sender, recipient, subject, bodyHtml, null, null);
    }

    /** A reply placed inside an existing Gmail thread. */
    public OutgoingEmail asReplyInThread(String threadId, String inReplyToMessageId) {
        return new OutgoingEmail(sender, recipient, subject, bodyHtml, threadId, inReplyToMessageId);
    }
}
