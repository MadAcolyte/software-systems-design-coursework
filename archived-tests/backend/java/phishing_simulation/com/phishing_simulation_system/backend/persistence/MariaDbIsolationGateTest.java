package phishing_simulation.com.phishing_simulation_system.backend.persistence;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/** Explicit MariaDB alternative: same ownership/constraint gate, with vendor validation. */
@EnabledIfSystemProperty(named = "mvp.mariadb.gate", matches = "true")
class MariaDbIsolationGateTest {
    @Test void dedicatedMariaDbOwnershipAndConstraints() {
        MvpPersistenceTest.verifyDedicatedDatabase("MVP_MARIADB_TEST_");
    }
}
