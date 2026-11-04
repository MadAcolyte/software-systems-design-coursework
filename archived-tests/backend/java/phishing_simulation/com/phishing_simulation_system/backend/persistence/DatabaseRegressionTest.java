package phishing_simulation.com.phishing_simulation_system.backend.persistence;

import org.junit.jupiter.api.Test;
import phishing_simulation.com.phishing_simulation_system.support.TwoOrganizationFixture;

/** Exercises the dedicated suite's recovery assertions offline; does not replace the MySQL gate. */
class DatabaseRegressionTest {
    @Test void recoveryChecksAreExecutableWithoutExternalServices() throws Exception {
        try (var db = new TwoOrganizationFixture()) {
            new phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork(db.factory).inTransaction(em -> {
                em.createQuery("from Campaign", phishing_simulation.com.phishing_simulation_system.domain.campaign.Campaign.class)
                        .getResultList().stream().filter(c -> c.getOrganization().getCode().equals("a")).forEach(c -> c.start());
                return null;
            });
            MySqlRegressionIT.verifyTransactionsAndRecovery(db.factory);
        }
    }
}
