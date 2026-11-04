package phishing_simulation.com.phishing_simulation_system.support;

import jakarta.persistence.*;
import org.flywaydb.core.Flyway;
import phishing_simulation.com.phishing_simulation_system.backend.persistence.*;
import phishing_simulation.com.phishing_simulation_system.service.auth.PasswordHasher;
import java.time.*;
import java.util.*;

/** Reusable migrated A/B dataset; never opens or resets a persistent database. */
public final class TwoOrganizationFixture implements AutoCloseable {
    public static final Instant NOW = Instant.parse("2026-10-21T12:00:00Z");
    public static final DemoSeedSettings SEED = new DemoSeedSettings(true, "fixture-password",
            List.of("controlled1@example.invalid", "controlled2@example.invalid", "controlled3@example.invalid"), "initial");
    private final java.sql.Connection keeper;
    public final Flyway flyway;
    public final EntityManagerFactory factory;
    public final DemoSeeder seeder;
    public TwoOrganizationFixture() {
        String url = "jdbc:h2:mem:mvp_" + UUID.randomUUID().toString().replace("-", "")
                + ";MODE=MySQL;NON_KEYWORDS=USER;DB_CLOSE_DELAY=0;TIME ZONE=UTC";
        try { keeper = java.sql.DriverManager.getConnection(url, "sa", ""); }
        catch (java.sql.SQLException failure) { throw new IllegalStateException(failure); }
        flyway = Flyway.configure().dataSource(url, "sa", "").locations("classpath:db/migration")
                .cleanDisabled(true).baselineOnMigrate(false).load();
        flyway.migrate();
        factory = Persistence.createEntityManagerFactory("MvpSimulation", Map.of(
                "jakarta.persistence.jdbc.driver", "org.h2.Driver", "jakarta.persistence.jdbc.url", url,
                "jakarta.persistence.jdbc.user", "sa", "jakarta.persistence.jdbc.password", "",
                "hibernate.hbm2ddl.auto", "none", "hibernate.jdbc.time_zone", "UTC"));
        seeder = new DemoSeeder(factory, Clock.fixed(NOW, ZoneOffset.UTC), new PasswordHasher());
        seeder.seed(SEED);
    }
    public long count(String entity) {
        try (var em = factory.createEntityManager()) { return em.createQuery("select count(e) from " + entity + " e", Long.class).getSingleResult(); }
    }
    /** Complete persisted rows, including target IDs, versions, associations and history.
     * Authentication audits are deliberately excluded; take snapshots after logging in. */
    public static Map<String, List<String>> snapshot(EntityManagerFactory factory) {
        try (var em = factory.createEntityManager()) {
            return em.unwrap(org.hibernate.Session.class).doReturningWork(connection -> {
                Map<String, List<String>> tables = new TreeMap<>();
                for (String table : List.of("Organization", "User", "PhishingTemplate", "Campaign",
                        "CampaignResult", "Conversation", "ChatMessage", "CampaignReport", "SimulationEvent",
                        "SimulationLog", "Rating", "Comment", "Training", "TrainingAssignment", "TrainingRating",
                        "OutboundJob", "InboundWork", "AiAttempt", "WorkTechnicalEvent", "MailboxSyncState",
                        "ProviderMessageIdentity", "ReportDecision", "WorkRetry", "WorkReconciliation")) {
                    List<String> rows = new ArrayList<>();
                    try (var statement = connection.createStatement();
                         var result = statement.executeQuery("select * from " + table)) {
                        while (result.next()) {
                            List<String> values = new ArrayList<>();
                            for (int column = 1; column <= result.getMetaData().getColumnCount(); column++)
                                values.add(result.getString(column));
                            rows.add(values.toString());
                        }
                    }
                    Collections.sort(rows);
                    tables.put(table, List.copyOf(rows));
                }
                return tables;
            });
        }
    }

    /** Optional adversarial identities, without changing the canonical demo seed counts. */
    public void addSameEmailManagers() {
        new phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork(factory).inTransaction(em -> {
            for (String code : List.of("a", "b")) {
                var org = em.createQuery("from Organization where code=:code",
                        phishing_simulation.com.phishing_simulation_system.domain.identity.Organization.class)
                        .setParameter("code", code).getSingleResult();
                var user = new phishing_simulation.com.phishing_simulation_system.domain.identity.User(org,
                        "Identical", "Manager", "shared@example.invalid", new PasswordHasher().hash(("password-" + code).toCharArray()),
                        phishing_simulation.com.phishing_simulation_system.domain.identity.UserRole.CYBERSECURITY_MANAGER,
                        NOW, phishing_simulation.com.phishing_simulation_system.domain.identity.AccountStatus.ACTIVE);
                user.verifyEmail(NOW); em.persist(user);
            }
            return null;
        });
    }
    @Override public void close() {
        factory.close();
        try { keeper.close(); } catch (java.sql.SQLException failure) { throw new IllegalStateException(failure); }
    }
}
