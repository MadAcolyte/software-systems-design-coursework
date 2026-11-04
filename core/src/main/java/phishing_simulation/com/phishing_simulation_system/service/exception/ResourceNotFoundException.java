package phishing_simulation.com.phishing_simulation_system.service.exception;

/**
 * Identical failure for absent, foreign, and mismatched nested resources; task6 maps this to 404.
 */
public final class ResourceNotFoundException extends IllegalArgumentException {
    public ResourceNotFoundException() {
        super("Resource not found");
    }
}
