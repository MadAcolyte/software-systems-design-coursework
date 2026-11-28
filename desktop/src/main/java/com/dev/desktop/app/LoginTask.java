package com.dev.desktop.app;

import com.dev.desktop.auth.AuthApiClient;
import com.dev.desktop.auth.AuthenticatedUser;
import com.dev.desktop.auth.LoginSession;
import java.io.IOException;
import java.util.concurrent.Callable;

/** Authenticates and loads the verified profile; run it off the JavaFX thread via {@code BackgroundTask}. */
final class LoginTask implements Callable<LoginTask.Result> {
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
    public Result call() throws IOException, InterruptedException {
        try {
            LoginSession session = authClient.login(email, password);
            return new Result(session, authClient.me(session));
        } finally {
            // Release the task's password reference after success or failure.
            password = null;
        }
    }
}
