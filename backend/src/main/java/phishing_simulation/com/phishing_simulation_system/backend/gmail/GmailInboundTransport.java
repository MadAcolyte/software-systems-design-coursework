package phishing_simulation.com.phishing_simulation_system.backend.gmail;

import java.util.List;

/**
 * Provider boundary for Gmail history/full synchronization.
 */
public interface GmailInboundTransport {
    /**
     * A null cursor requests the provider's supported initial/full sync.
     */
    Page sync(String cursor) throws Exception;

    record Page(String nextCursor, boolean complete, List<GmailTransport.Observed> messages) {
        public Page {
            messages = List.copyOf(messages);
        }
    }
}
