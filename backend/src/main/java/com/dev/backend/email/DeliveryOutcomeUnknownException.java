package com.dev.backend.email;

/** The provider may already have accepted the message; it must never be retried automatically. */
public class DeliveryOutcomeUnknownException extends RuntimeException {
    public DeliveryOutcomeUnknownException(String message) {
        super(message);
    }
}
