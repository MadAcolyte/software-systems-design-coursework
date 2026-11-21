package com.dev.backend.ai;

/**
 * Writes the next in-character reply that nudges a suspicious recipient toward the training link.
 * Implementations isolate one AI provider; callers depend on this port, not on the provider,
 * so a different model can be substituted during application setup.
 */
public interface AiReplyGenerator {

    /**
     * @return a plain-text reply body to send as the persona; never null or blank
     * @throws AiReplyUnavailableException if the provider could not be reached or returned nothing usable
     */
    String composeReply(PersuasionContext context);
}
