package com.dev.backend.error;

/** The request is valid, but the current state of the data does not allow it (for example a non-draft edit). */
public class ConflictException extends RuntimeException {
    public ConflictException(String message) {
        super(message);
    }
}
