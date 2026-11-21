package com.dev.desktop.manager;

import com.dev.desktop.Constants;
import com.dev.desktop.auth.AuthenticationException;
import javafx.concurrent.Task;

import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** Shared by the manager and analyst screens. */
public final class ManagerRequest {
    private ManagerRequest() {}

    /** Runs I/O on a daemon thread and reports the outcome on the JavaFX application thread. */
    public static <T> void run(String name, Callable<T> operation, Consumer<T> success, Consumer<String> failure) {
        Task<T> task = new Task<>() {
            @Override
            protected T call() throws Exception {
                return operation.call();
            }
        };
        task.setOnSucceeded(event -> success.accept(task.getValue()));
        task.setOnFailed(event -> {
            Throwable cause = task.getException();
            failure.accept(cause instanceof ManagerApiClient.ApiException || cause instanceof AuthenticationException
                    ? cause.getMessage() : Constants.SERVER_CONNECTION_FAILED);
        });
        Thread worker = new Thread(task, name);
        worker.setDaemon(true);
        worker.start();
    }
}
