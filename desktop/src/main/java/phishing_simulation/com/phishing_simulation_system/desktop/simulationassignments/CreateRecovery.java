package phishing_simulation.com.phishing_simulation_system.desktop.simulationassignments;

import phishing_simulation.com.phishing_simulation_system.desktop.api.ApiException;

/** A failed response is not proof that the backend rejected a create command. */
final class CreateRecovery {
    private boolean uncertain;
    private boolean refreshed;

    static boolean outcomeUnknown(Throwable error) {
        if (!(error instanceof ApiException api)) return true;
        return api.status() >= 500 || api.status() == 408
                || api.status() == 0 && !"BUSY".equals(api.code());
    }

    void markUnknown() { uncertain = true; refreshed = false; }
    void beginRefresh() { if (uncertain) refreshed = false; }
    void refreshed() { if (uncertain) refreshed = true; }
    boolean uncertain() { return uncertain; }
    boolean canAcknowledge() { return uncertain && refreshed; }
    void acknowledge() {
        if (!canAcknowledge()) throw new IllegalStateException("Refresh campaigns before reviewing the outcome.");
        clear();
    }
    void clear() { uncertain = false; refreshed = false; }

    String message() {
        return "The save outcome is unknown; the campaign may have been created. Your entries are preserved. "
                + (refreshed ? "Review the refreshed campaigns, then choose Review save outcome."
                : "Refresh campaigns before reviewing the save outcome.")
                + " A matching name alone does not prove which request created a campaign.";
    }
}
