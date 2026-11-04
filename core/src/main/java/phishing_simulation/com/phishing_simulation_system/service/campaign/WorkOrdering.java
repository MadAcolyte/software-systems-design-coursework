package phishing_simulation.com.phishing_simulation_system.service.campaign;

import java.util.function.Supplier;

/**
 * Single-instance ordering: campaign gate before database campaign/result locks.
 * The gate also spans provider calls, so lifecycle commands cannot interleave with dispatch.
 * Fixed stripes bound memory; unrelated campaigns may occasionally share a gate.
 */
public final class WorkOrdering {
    private static final Object[] GATES = new Object[256];

    static {
        for (int i = 0; i < GATES.length; i++) GATES[i] = new Object();
    }

    private WorkOrdering() {
    }

    public static <T> T campaign(long id, Supplier<T> action) {
        synchronized (GATES[Math.floorMod(Long.hashCode(id), GATES.length)]) {
            return action.get();
        }
    }
}
