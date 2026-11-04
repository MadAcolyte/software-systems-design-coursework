package phishing_simulation.com.phishing_simulation_system.backend.gmail;

import java.util.Set;

/**
 * Small replaceable REST boundary. A send is invoked at most once per dispatch.
 */
public interface GmailTransport {
    String mailbox() throws Exception;

    Accepted send(byte[] mime, String threadId) throws Exception;

    Observed fetch(String gmailId) throws Exception;

    /**
     * Complete exact RFC ID search, including SENT verification by the caller.
     */
    default java.util.List<Observed> findSent(String messageId) throws Exception {
        throw new UnsupportedOperationException("Reconciliation lookup unavailable");
    }

    record Accepted(String id, String threadId) {
    }

    record Observed(String id, String threadId, Set<String> labels, byte[] raw) {
    }

    final class Rejected extends Exception {
        private final int status;

        public Rejected() {
            this(400);
        }

        public Rejected(int status) {
            super("Gmail rejected the request (HTTP " + status + ")");
            this.status = status;
        }

        public int status() {
            return status;
        }
    }
}
