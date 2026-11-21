package com.dev.backend.persuasion;

import com.dev.backend.ai.PersuasionContext;

/**
 * Everything the worker needs after a target reply is recorded: the AI input and the addressing to
 * send the answer back in the same thread. Produced inside a transaction, used for the external calls
 * outside one, so no entity is carried across the transaction boundary.
 */
public record PreparedReply(
        long organizationId,
        String sender,
        String recipient,
        String subject,
        String threadId,
        String inReplyToMessageId,
        Long conversationId,
        PersuasionContext context) {
}
