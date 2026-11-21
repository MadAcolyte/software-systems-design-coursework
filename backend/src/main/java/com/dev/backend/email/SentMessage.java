package com.dev.backend.email;

/**
 * Identifiers the provider returns after accepting a message. The thread ID lets a later reply be
 * placed in the same conversation and lets an incoming reply be matched back to its participant.
 */
public record SentMessage(String messageId, String threadId) {
}
