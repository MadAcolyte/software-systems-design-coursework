package com.dev.desktop.api;

/**
 * What a screen tells the user when a request fails with 400, 403, 404 or 409. The wording depends on what
 * the screen was doing, so each API client supplies its own; the constants cover every other failure.
 */
public record ApiErrorMessages(String invalidInput, String accessDenied, String notFound, String conflict) {
    public static final String REQUEST_FAILED = "The server could not complete the operation. Please try again.";
    public static final String INVALID_RESPONSE = "The server returned invalid data.";
    public static final String ACCESS_DENIED = "You do not have permission to perform this operation.";
    public static final String NOT_FOUND = "This item no longer exists. Refresh the list.";
    public static final String SESSION_EXPIRED = "Your session has expired. Please sign in again.";
    public static final String SERVER_CONNECTION_FAILED = "Cannot connect to the server. Please try again.";
}
