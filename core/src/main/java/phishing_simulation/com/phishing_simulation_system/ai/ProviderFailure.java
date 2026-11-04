package phishing_simulation.com.phishing_simulation_system.ai;

/**
 * Fixed safe error information, never provider bodies, credentials or exception causes.
 */
public final class ProviderFailure extends Exception {
    private final Kind kind;

    public ProviderFailure(Kind kind) {
        super(kind.name());
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }

    public boolean recoverable() {
        return kind == Kind.TIMEOUT || kind == Kind.INTERRUPTED
                || kind == Kind.UNAVAILABLE || kind == Kind.RATE_LIMITED;
    }

    public enum Kind {
        TIMEOUT,
        INTERRUPTED,
        UNAVAILABLE,
        RATE_LIMITED,
        CONFIGURATION,
        MALFORMED,
        REFUSED
    }
}
