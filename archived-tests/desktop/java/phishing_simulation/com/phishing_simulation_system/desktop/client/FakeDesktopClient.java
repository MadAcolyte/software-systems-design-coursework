package phishing_simulation.com.phishing_simulation_system.desktop.client;

import phishing_simulation.com.phishing_simulation_system.desktop.api.*;
import java.util.concurrent.*;

public final class FakeDesktopClient implements DesktopClient {
    final CompletableFuture<SessionDto> login = new CompletableFuture<>();
    final CompletableFuture<Void> logout = new CompletableFuture<>();
    CompletableFuture<SessionDto> current = new CompletableFuture<>();
    final CompletableFuture<String> response = new CompletableFuture<>();
    boolean closed;
    String organization;
    String email;
    String password;
    public CompletionStage<SessionDto> login(String organization, String email, String password) {
        this.organization = organization;
        this.email = email;
        this.password = password;
        return login;
    }
    public CompletionStage<SessionDto> currentSession() { return current; }
    public CompletionStage<Void> logout() { return logout; }
    @SuppressWarnings("unchecked")
    public <T> CompletionStage<T> request(String method, String path, Object body, Class<T> type) {
        if (type.isArray())
            return CompletableFuture.completedFuture((T) java.lang.reflect.Array.newInstance(type.getComponentType(), 0));
        return (CompletionStage<T>) response;
    }
    public void close() { closed = true; }
    public static SessionDto view(String organization, String role) {
        return new SessionDto(new SessionDto.User(1, 2, organization, "Demo " + organization, role), "token-" + organization);
    }
}
