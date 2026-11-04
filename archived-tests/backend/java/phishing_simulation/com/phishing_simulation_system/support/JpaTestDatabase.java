package phishing_simulation.com.phishing_simulation_system.support;

import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Persistence;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork;

import java.util.Map;
import java.util.UUID;

/** Isolated database for tests of the production JPA repositories. */
public final class JpaTestDatabase implements AutoCloseable {
    private final java.sql.Connection keeper;
    private final EntityManagerFactory factory;
    private final JpaUnitOfWork work;

    private final phishing_simulation.com.phishing_simulation_system.domain.identity.Organization organization =
            new phishing_simulation.com.phishing_simulation_system.domain.identity.Organization("test-a", "Test A");
    public JpaTestDatabase() {
        String url = "jdbc:h2:mem:phishing_" + UUID.randomUUID().toString().replace("-", "")
                + ";MODE=MySQL;NON_KEYWORDS=USER;DB_CLOSE_DELAY=0";
        try { keeper = java.sql.DriverManager.getConnection(url,"sa",""); }
        catch (java.sql.SQLException failure) { throw new IllegalStateException(failure); }
        // Durable tables intentionally use SQL repositories rather than shared entity mappings.
        // Use the real versioned schema so legacy service tests exercise activation jobs too.
        org.flywaydb.core.Flyway.configure().dataSource(url,"sa","").locations("classpath:db/migration")
                .cleanDisabled(true).load().migrate();
        factory = Persistence.createEntityManagerFactory("PhishingSimulation", Map.of(
                "jakarta.persistence.jdbc.driver", "org.h2.Driver", "jakarta.persistence.jdbc.url",url,
                "jakarta.persistence.jdbc.user","sa", "jakarta.persistence.jdbc.password","",
                // H2 MySQL-mode LONGTEXT is VARCHAR rather than CLOB; real-server
                // mapping validation is covered by the dedicated database gate.
                "hibernate.hbm2ddl.auto","none", "hibernate.show_sql","false"));
        work = new JpaUnitOfWork(factory);
        work.inTransaction(em -> { em.persist(organization); return null; });
    }
    public phishing_simulation.com.phishing_simulation_system.domain.identity.Organization organization() { return organization; }

    public EntityManagerFactory factory() {
        return factory;
    }

    public JpaUnitOfWork work() {
        return work;
    }

    @Override
    public void close() {
        factory.close();
        try { keeper.close(); } catch (java.sql.SQLException failure) { throw new IllegalStateException(failure); }
    }
}
