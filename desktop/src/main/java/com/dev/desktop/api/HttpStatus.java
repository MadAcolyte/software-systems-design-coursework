package com.dev.desktop.api;

/** The HTTP status codes the desktop reacts to. */
public final class HttpStatus {
    public static final int OK = 200;
    public static final int NO_CONTENT = 204;
    public static final int BAD_REQUEST = 400;
    public static final int UNAUTHORIZED = 401;
    public static final int FORBIDDEN = 403;
    public static final int NOT_FOUND = 404;
    public static final int CONFLICT = 409;

    private HttpStatus() {
    }

    public static boolean isSuccess(int status) {
        return status >= 200 && status < 300;
    }
}
