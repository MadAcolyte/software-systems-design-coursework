package com.dev.backend.gmail;

import java.util.regex.Pattern;

/**
 * Google error bodies may echo tokens or email content, but their short error codes, such as
 * "invalid_grant" or "insufficientPermissions", are fixed identifiers that explain a failure safely.
 */
final class GoogleErrorCodes {
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_]{1,64}");

    private GoogleErrorCodes() {}

    /** Returns " (code)" for a plain identifier, or an empty string for anything else. */
    static String suffix(String code) {
        return code != null && IDENTIFIER.matcher(code).matches() ? " (" + code + ")" : "";
    }
}
