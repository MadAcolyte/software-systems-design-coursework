package com.dev.backend.email;

/**
 * Reading the mailbox failed. Messages carry only a status or exception type; provider bodies can
 * contain tokens or email content, so they are never chained or exposed.
 */
public class InboxReadException extends RuntimeException {
    public InboxReadException(String message) {
        super(message);
    }
}
