package phishing_simulation.com.phishing_simulation_system.desktop.client;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** Captures a synchronously assembled group of reads; never accepts a mutation. */
final class ReadRequests implements ReadClient, AutoCloseable {
    private final DesktopClient delegate;
    private final List<CompletableFuture<?>> requests = new ArrayList<>();
    private boolean sealed;

    ReadRequests(DesktopClient delegate) { this.delegate = delegate; }

    @Override
    public synchronized <T> CompletionStage<T> get(String path, Class<T> type) {
        if (sealed) throw new IllegalStateException("Build all read requests before returning the operation stage.");
        var stage = delegate.get(path, type);
        requests.add(stage.toCompletableFuture());
        return stage;
    }

    synchronized void seal() { sealed = true; }

    @Override
    public synchronized void close() {
        sealed = true;
        requests.forEach(request -> request.cancel(true));
        requests.clear();
    }

}
