package com.dev.backend.error;

/** The requested item does not exist or is outside the caller's organization. */
public class NotFoundException extends RuntimeException {
    public NotFoundException(String message) {
        super(message);
    }
}
