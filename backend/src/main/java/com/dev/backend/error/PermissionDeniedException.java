package com.dev.backend.error;

/** The authenticated user is not allowed to perform this operation on this data. */
public class PermissionDeniedException extends RuntimeException {
    public PermissionDeniedException(String message) {
        super(message);
    }
}
