package com.dev.desktop.http;

import java.io.IOException;

/** A failed API call. Its message is always written by the desktop, never copied from a server body. */
public class ApiException extends IOException {
    public ApiException(String message) {
        super(message);
    }
}
