package phishing_simulation.com.phishing_simulation_system.backend.gmail;

/**
 * Gmail history retention ended before the persisted cursor.
 */
public final class ExpiredGmailCursorException extends Exception {
    public ExpiredGmailCursorException() {
        super("Gmail synchronization cursor expired");
    }
}
