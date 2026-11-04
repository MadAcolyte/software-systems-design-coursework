package phishing_simulation.com.phishing_simulation_system.desktop.common;

/** Cleanup must continue even when one screen or request fails to release itself. */
public final class ScreenLifecycle {
    private static final System.Logger LOG = System.getLogger(ScreenLifecycle.class.getName());
    private ScreenLifecycle() {}

    public static void dispose(AutoCloseable handle) {
        if (handle == null) return;
        try {
            handle.close();
        } catch (Exception error) {
            LOG.log(System.Logger.Level.WARNING, "Desktop cleanup failed.", error);
        }
    }

    public static void loadFailed(String resource, Exception error) {
        LOG.log(System.Logger.Level.ERROR, "Could not load desktop view " + resource, error);
    }
}
