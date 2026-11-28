package com.dev.desktop.common;

import java.awt.Desktop;
import java.net.URI;

/** Best-effort opening of a URL in the system browser; callers also show the URL for manual use. */
public final class BrowserLauncher {
    private BrowserLauncher() {}

    /** Attempts to open the URL on a background thread so the JavaFX thread never blocks. */
    public static void openInBackground(String url) {
        Thread opener = new Thread(() -> {
            try {
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                    Desktop.getDesktop().browse(URI.create(url));
                }
            } catch (RuntimeException | java.io.IOException ignored) {
                // The caller always shows the URL so the user can open it manually.
            }
        }, "open-browser");
        opener.setDaemon(true);
        opener.start();
    }
}
