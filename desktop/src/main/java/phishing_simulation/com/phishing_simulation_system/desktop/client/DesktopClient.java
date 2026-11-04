package phishing_simulation.com.phishing_simulation_system.desktop.client;
import java.util.concurrent.CompletionStage;
import phishing_simulation.com.phishing_simulation_system.desktop.api.SessionDto;

/** One independent backend cookie session. All operations return without waiting for HTTP. */
public interface DesktopClient extends AutoCloseable, ReadClient {
    CompletionStage<SessionDto> login(String organizationCode, String email, String password);
    CompletionStage<SessionDto> currentSession();
    CompletionStage<Void> logout();
    <T> CompletionStage<T> request(String method, String path, Object body, Class<T> responseType);
    @Override default <T> CompletionStage<T> get(String path, Class<T> responseType) {
        return request("GET", path, null, responseType);
    }
    @Override void close();
}
