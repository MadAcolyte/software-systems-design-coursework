package com.dev.backend.ai;

/**
 * The AI provider could not be reached or returned nothing usable.
 * Messages carry only a status or exception type; provider bodies may echo the prompt or API key,
 * so they are never chained or exposed.
 */
public class AiReplyUnavailableException extends RuntimeException {
    public AiReplyUnavailableException(String message) {
        super(message);
    }
}
