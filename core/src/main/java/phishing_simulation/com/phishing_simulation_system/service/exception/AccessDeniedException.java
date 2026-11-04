package phishing_simulation.com.phishing_simulation_system.service.exception;

/**
 * Same-organization role/ownership denial; task6 maps this to 403.
 */
public final class AccessDeniedException extends IllegalArgumentException {
    public AccessDeniedException() {
        super("Access denied");
    }
}
