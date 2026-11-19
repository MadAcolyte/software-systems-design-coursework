package com.dev.desktop.auth;

import java.io.IOException;

/** Authentication failure with a message safe to display in the login form. */
public class AuthenticationException extends IOException {
    public AuthenticationException(String message) {
        super(message);
    }
}
