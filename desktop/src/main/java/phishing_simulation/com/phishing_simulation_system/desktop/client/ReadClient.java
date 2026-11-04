package phishing_simulation.com.phishing_simulation_system.desktop.client;

import java.util.concurrent.CompletionStage;

/** Read capability used by cancellable screen operations. */
public interface ReadClient {
    <T> CompletionStage<T> get(String path, Class<T> responseType);
}
