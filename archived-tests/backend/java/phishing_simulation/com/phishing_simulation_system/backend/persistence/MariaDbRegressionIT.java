package phishing_simulation.com.phishing_simulation_system.backend.persistence;

import org.junit.jupiter.api.Test;

/** Full selected-server gate under the MariaDB alternative authorized in task-index.md. */
class MariaDbRegressionIT {
    @Test void migrationsConstraintsLocksRollbackAndRestart() throws Exception {
        MySqlRegressionIT.verifyDedicatedServer("MVP_MARIADB_TEST_");
    }
}
