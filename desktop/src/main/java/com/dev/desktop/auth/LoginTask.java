package com.dev.desktop.auth;

import javafx.concurrent.Task;

import java.io.IOException;

/** Authenticates and loads the verified profile on a background thread. */
final class LoginTask extends Task<LoginTask.Result> {
    private final AuthApiClient authClient;
    private final String email;
    private String password;

    record Result(LoginSession session, AuthenticatedUser profile) {}

    LoginTask(AuthApiClient authClient, String email, String password) {
        this.authClient = authClient;
        this.email = email;
        this.password = password;
    }

    @Override
    protected Result call() throws IOException, InterruptedException {
        try {
            LoginSession session = authClient.login(email, password);
            return new Result(session, authClient.me(session));
        } finally {
            // Release the task's password reference after success or failure.
            password = null;
        }
    }
}
