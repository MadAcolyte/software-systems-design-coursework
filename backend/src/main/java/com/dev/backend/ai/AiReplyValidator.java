package com.dev.backend.ai;

/**
 * Decides whether a generated persuasion reply is safe and good enough to send.
 * Callers depend on this port, not on the provider that performs the review.
 */
public interface AiReplyValidator {

    /**
     * @return an approval, or a rejection with a short reason the caller may log
     * @throws AiReplyUnavailableException if the review itself could not be performed;
     *                                     the reply must then be treated as not approved
     */
    ReplyVerdict validate(PersuasionContext context, String reply);
}
