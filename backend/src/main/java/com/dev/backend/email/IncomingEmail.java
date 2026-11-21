package com.dev.backend.email;

/**
 * One message read back from the mailbox. {@code rfcMessageId} is the RFC 5322 Message-ID, used both
 * to thread a reply to it and to avoid processing the same message twice; {@code fromEmail} tells the
 * recipient's reply apart from our own sent messages in the same thread.
 */
public record IncomingEmail(String threadId, String rfcMessageId, String fromEmail, String text) {
}
