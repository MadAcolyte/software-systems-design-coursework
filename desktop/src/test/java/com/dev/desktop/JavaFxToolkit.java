package com.dev.desktop;

import javafx.application.Platform;

import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** JavaFX can start only once per JVM, so every view test shares one toolkit and none of them exits it. */
public final class JavaFxToolkit {
    private static boolean started;

    private JavaFxToolkit() {}

    public static synchronized void start() throws Exception {
        if (started) {
            return;
        }
        FutureTask<Void> ready = new FutureTask<>(() -> {
            Platform.setImplicitExit(false);
            return null;
        });
        Platform.startup(ready);
        ready.get(10, TimeUnit.SECONDS);
        started = true;
    }
}
