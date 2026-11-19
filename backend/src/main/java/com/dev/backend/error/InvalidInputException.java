package com.dev.backend.error;

/** The caller sent missing or malformed data; the request can succeed once the input is corrected. */
public class InvalidInputException extends RuntimeException {
    public InvalidInputException(String message) {
        super(message);
    }
}
