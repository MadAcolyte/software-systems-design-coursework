package com.dev.desktop.common;

import com.dev.desktop.api.ApiErrorMessages;
import com.dev.desktop.api.ApiException;
import com.dev.desktop.auth.AuthenticationException;
import javafx.concurrent.Task;

import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** Runs blocking API calls on a daemon thread and reports the outcome on the JavaFX application thread. */
public final class BackgroundTask {
    private BackgroundTask() {
    }

    /**
     * @param failure receives a message safe to show: the API's own message, or a generic connection
     *                error for anything unexpected (network failures, bugs)
     */
    public static <T> void run(String name, Callable<T> operation, Consumer<T> success, Consumer<String> failure) {
        Task<T> task = new Task<>() {
            @Override
            protected T call() throws Exception {
                return operation.call();
            }
        };
        task.setOnSucceeded(event -> success.accept(task.getValue()));
        task.setOnFailed(event -> failure.accept(safeMessage(task.getException())));

        Thread worker = new Thread(task, name);
        worker.setDaemon(true);
        worker.start();
    }

    private static String safeMessage(Throwable cause) {
        boolean hasSafeMessage = cause instanceof ApiException || cause instanceof AuthenticationException;
        return hasSafeMessage ? cause.getMessage() : ApiErrorMessages.SERVER_CONNECTION_FAILED;
    }
}
