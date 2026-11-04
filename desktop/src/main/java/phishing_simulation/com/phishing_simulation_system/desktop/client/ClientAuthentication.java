package phishing_simulation.com.phishing_simulation_system.desktop.client;

import phishing_simulation.com.phishing_simulation_system.desktop.api.ApiException;
import phishing_simulation.com.phishing_simulation_system.desktop.api.SessionDto;

import java.io.IOException;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.util.List;
import java.util.Map;

/** Coordinates session credentials with cookie callbacks that may arrive during shutdown. */
final class ClientAuthentication extends CookieManager implements AutoCloseable {
    private String csrfToken;
    private boolean closed;

    ClientAuthentication() {
        super(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER);
    }

    synchronized void validateAndStoreSession(SessionDto session) {
        requireOpen();
        if (session == null || session.user() == null || session.user().organizationCode() == null
                || session.user().role() == null || session.csrfToken() == null
                || session.csrfToken().isBlank()) {
            throw new ApiException(0, "INVALID_RESPONSE",
                    "The backend returned an invalid session response.", Map.of(), null);
        }
        csrfToken = session.csrfToken();
    }

    synchronized String csrfToken() {
        requireOpen();
        return csrfToken;
    }

    synchronized void clearAuthentication() {
        csrfToken = null;
        getCookieStore().removeAll();
    }

    @Override
    public synchronized Map<String, List<String>> get(URI uri, Map<String, List<String>> headers)
            throws IOException {
        return closed ? Map.of() : super.get(uri, headers);
    }

    @Override
    public synchronized void put(URI uri, Map<String, List<String>> headers) throws IOException {
        if (!closed) {
            super.put(uri, headers);
        }
    }

    @Override
    public synchronized void close() {
        closed = true;
        clearAuthentication();
    }

    private void requireOpen() {
        if (closed) {
            throw new IllegalStateException("Client closed");
        }
    }
}
