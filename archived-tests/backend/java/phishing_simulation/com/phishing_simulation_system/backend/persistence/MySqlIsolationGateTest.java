package phishing_simulation.com.phishing_simulation_system.backend.persistence;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/** Opt-in gate fails closed when credentials are absent; never silently counts a skip as evidence. */
@EnabledIfSystemProperty(named = "mvp.mysql.gate", matches = "true")
class MySqlIsolationGateTest {
    @Test void dedicatedMySqlOwnershipAndConstraints() {
        MvpPersistenceTest.verifyDedicatedDatabase("MVP_MYSQL_TEST_");
    }
}
