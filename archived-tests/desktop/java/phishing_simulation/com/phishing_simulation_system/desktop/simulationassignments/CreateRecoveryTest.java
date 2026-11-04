package phishing_simulation.com.phishing_simulation_system.desktop.simulationassignments;

import org.junit.jupiter.api.Test;
import phishing_simulation.com.phishing_simulation_system.desktop.api.ApiException;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class CreateRecoveryTest {
    @Test void onlyDefiniteRejectionsPermitAnOrdinaryRetry() {
        for (int status : new int[]{400, 401, 403, 404, 409})
            assertFalse(CreateRecovery.outcomeUnknown(error(status, "REJECTED")));
        assertFalse(CreateRecovery.outcomeUnknown(error(0, "BUSY")));
        for (int status : new int[]{0, 408, 500, 503})
            assertTrue(CreateRecovery.outcomeUnknown(error(status, "TIMEOUT")));
        assertTrue(CreateRecovery.outcomeUnknown(new IllegalStateException()));
        assertTrue(CreateRecovery.outcomeUnknown(error(0, "INVALID_RESPONSE")));
    }

    @Test void freshServerReadAndExplicitReviewAreBothRequired() {
        var recovery = new CreateRecovery();
        recovery.markUnknown();
        assertTrue(recovery.uncertain());
        assertFalse(recovery.canAcknowledge());
        assertThrows(IllegalStateException.class, recovery::acknowledge);
        recovery.refreshed();
        assertTrue(recovery.canAcknowledge());
        assertTrue(recovery.uncertain(), "A matching list never acknowledges a save automatically");
        recovery.beginRefresh();
        assertFalse(recovery.canAcknowledge());
        recovery.refreshed();
        recovery.acknowledge();
        assertFalse(recovery.uncertain());
    }

    private ApiException error(int status, String code) {
        return new ApiException(status, code, "Failure", Map.of(), null);
    }
}
