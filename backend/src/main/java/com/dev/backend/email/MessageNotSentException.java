package com.dev.backend.email;

/** Sending stopped before any request reached the provider, so the message was certainly not sent. */
public class MessageNotSentException extends RuntimeException {
    public MessageNotSentException(String message) {
        super(message);
    }
}
