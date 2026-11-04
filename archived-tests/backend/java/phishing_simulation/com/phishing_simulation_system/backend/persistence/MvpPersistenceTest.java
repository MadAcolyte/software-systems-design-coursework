package phishing_simulation.com.phishing_simulation_system.backend.persistence;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import phishing_simulation.com.phishing_simulation_system.support.TwoOrganizationFixture;
import phishing_simulation.com.phishing_simulation_system.domain.identity.*;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import phishing_simulation.com.phishing_simulation_system.service.auth.PasswordHasher;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class MvpPersistenceTest {
    @Test void rejectsLegacyAndApplicationTestTargets() {
        for (String url : List.of("jdbc:mysql://localhost:3306/PhishingSimJDBC", "jdbc:mysql://localhost:3306/mysql",
                "jdbc:mysql://localhost/phishing_mvp?sessionVariables=sql_mode=", "jdbc:h2:file:legacy"))
            assertThrows(IllegalArgumentException.class, () -> new MvpDatabaseSettings(url, "user", ""));
        var settings = MvpDatabaseSettings.from(Map.of("MVP_DB_USER", "user", "MVP_DB_PASSWORD", "",
                "PHISHING_DB_URL", "jdbc:mysql://localhost/PhishingSimJDBC"));
        assertEquals("jdbc:mariadb://localhost:3306/phishing_mvp", settings.url());
        assertEquals("org.mariadb.jdbc.Driver", settings.driverClass());
        assertEquals("org.hibernate.dialect.MariaDBDialect", settings.dialectClass());
        var mysql = new MvpDatabaseSettings("jdbc:mysql://localhost:3306/phishing_mvp", "user", "");
        assertEquals("com.mysql.cj.jdbc.Driver", mysql.driverClass());
        assertEquals("org.hibernate.dialect.MySQLDialect", mysql.dialectClass());
        assertTrue(settings.connectionUrl().endsWith("connectTimeout=5000&socketTimeout=60000"));
        assertThrows(IllegalArgumentException.class, settings::requireTestSchema);
        assertThrows(IllegalArgumentException.class, mysql::requireTestSchema);
        for (String url : List.of("jdbc:mysql://localhost/phishing_mvp_test_",
                "jdbc:mysql://localhost/phishing_mvp_test_run/../phishing_mvp",
                "jdbc:mysql://localhost/phishing_mvp_test_run?sessionVariables=sql_mode=",
                "jdbc:mysql://localhost/phishing_mvp_test_run%2fphishing_mvp"))
            assertThrows(IllegalArgumentException.class, () -> new MvpDatabaseSettings(url,"user",""));
        new MvpDatabaseSettings("jdbc:mysql://localhost/phishing_mvp_test_run","user","").requireTestSchema();
        assertThrows(IllegalArgumentException.class, () -> DemoSeedSettings.from(Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new DemoSeedSettings(true, "password", List.of("a@b.invalid"), "initial"));
    }
    @Test void normalizesIdentityAndRejectsMissingOwnership() {
        assertEquals("a", new Organization(" A ", "Org A").getCode());
        assertThrows(IllegalArgumentException.class, () -> new Organization("../legacy", "Legacy"));
        try (var fixture = new TwoOrganizationFixture(); var em = fixture.factory.createEntityManager()) {
            assertThrows(RuntimeException.class, () -> {
                em.getTransaction().begin();
                em.persist(new User("No", "Organization", "null@example.invalid", "hash", UserRole.EMPLOYEE,
                        TwoOrganizationFixture.NOW, AccountStatus.ACTIVE));
                em.getTransaction().commit();
            });
            if (em.getTransaction().isActive()) em.getTransaction().rollback();
        }
    }
    @Test void migrationsAndSeedsAreRepeatableAndPreserveHistory() {
        try (var fixture = new TwoOrganizationFixture()) {
            assertEquals(0, fixture.flyway.migrate().migrationsExecuted);
            fixture.flyway.validate();
            assertEquals(2, fixture.count("Organization"));
            assertEquals(10, fixture.count("User"));
            assertEquals(2, fixture.count("PhishingTemplate"));
            assertEquals(2, fixture.count("Campaign"));
            assertEquals(6, fixture.count("CampaignResult"));
            String hash;
            Long campaignId;
            try (var em = fixture.factory.createEntityManager()) {
                em.getTransaction().begin();
                var users = em.createQuery("from User", User.class).getResultList();
                assertTrue(users.stream().allMatch(User::canLogin));
                assertTrue(new PasswordHasher().verify("fixture-password".toCharArray(), users.getFirst().getPasswordHash()));
                User manager = users.stream().filter(u -> "demo-a-manager".equals(u.getSeedKey())).findFirst().orElseThrow();
                manager.setPasswordHash("changed-password-preserved"); hash = manager.getPasswordHash();
                Campaign campaign = em.createQuery("from Campaign where seedKey = 'demo-a-campaign-initial'", Campaign.class).getSingleResult();
                campaignId = campaign.getId(); campaign.start();
                var result = campaign.getTargets().getFirst();
                result.markSent(campaign.getSchedule().getStartsAt());
                result.recordClicked(campaign.getSchedule().getStartsAt().plusSeconds(1));
                em.getTransaction().commit();
            }
            // Rerun far beyond the old campaign window: never reset it or its outcome.
            new DemoSeeder(fixture.factory, Clock.fixed(TwoOrganizationFixture.NOW.plus(Duration.ofDays(30)), ZoneOffset.UTC), new PasswordHasher())
                    .seed(TwoOrganizationFixture.SEED);
            assertEquals(10, fixture.count("User")); assertEquals(2, fixture.count("Campaign")); assertEquals(6, fixture.count("CampaignResult"));
            try (var em = fixture.factory.createEntityManager()) {
                assertEquals(hash, em.createQuery("from User where seedKey = 'demo-a-manager'", User.class).getSingleResult().getPasswordHash());
                var campaign = em.find(Campaign.class, campaignId);
                assertEquals(CampaignStatus.ACTIVE, campaign.getStatus());
                assertEquals(SimulationOutcome.FAILED, campaign.getTargets().getFirst().getOutcome());
            }
            fixture.seeder.seed(new DemoSeedSettings(true, "different-password", TwoOrganizationFixture.SEED.recipientsA(), "next-window"));
            assertEquals(4, fixture.count("Campaign")); assertEquals(12, fixture.count("CampaignResult")); assertEquals(10, fixture.count("User"));
        }
    }
    @Test void enforcesTenantEmailAndRelationshipConstraints() {
        try (var fixture = new TwoOrganizationFixture()) { verifyTenantConstraints(fixture.factory); }
    }
    private static void verifyTenantConstraints(EntityManagerFactory factory) {
        try (var em = factory.createEntityManager()) {
            var a = em.createQuery("from Organization where code = 'a'", Organization.class).getSingleResult();
            var b = em.createQuery("from Organization where code = 'b'", Organization.class).getSingleResult();
            em.getTransaction().begin();
            em.persist(new User(a, "Same", "Email", " SHARED@example.invalid ", "hash", UserRole.EMPLOYEE, TwoOrganizationFixture.NOW, AccountStatus.ACTIVE));
            em.persist(new User(b, "Same", "Email", "shared@example.invalid", "hash", UserRole.EMPLOYEE, TwoOrganizationFixture.NOW, AccountStatus.ACTIVE));
            em.getTransaction().commit();
            assertThrows(RuntimeException.class, () -> {
                em.getTransaction().begin();
                em.persist(new User(a, "Duplicate", "Email", "SHARED@example.invalid", "hash", UserRole.EMPLOYEE, TwoOrganizationFixture.NOW, AccountStatus.ACTIVE));
                em.getTransaction().commit();
            });
            if (em.getTransaction().isActive()) em.getTransaction().rollback();
            var ca = em.createQuery("from Campaign where seedKey = 'demo-a-campaign-initial'", Campaign.class).getSingleResult();
            var cb = em.createQuery("from Campaign where seedKey = 'demo-b-campaign-initial'", Campaign.class).getSingleResult();
            ca.getTargets().size(); cb.getTargets().size();
            var draft = new Campaign("Foreign target check", ca.getTemplate(), ca.getManager(), ca.getAnalyst(), ca.getSchedule(), ca.getCreatedAt());
            assertThrows(IllegalArgumentException.class, () -> draft.addTarget(cb.getTargets().getFirst().getTargetEmployee(), ca.getSchedule().getStartsAt()));
            assertThrows(IllegalArgumentException.class, () -> new Campaign("Foreign", cb.getTemplate(), ca.getManager(), ca.getAnalyst(), ca.getSchedule(), ca.getCreatedAt()));
            // Raw writes bypass callbacks: the schema must still reject foreign associations and duplicate targets.
            assertRejectedSql(em, "update Campaign set analyst_id = " + cb.getAnalyst().getId() + " where id = " + ca.getId());
            assertRejectedSql(em, "update PhishingTemplate set manager_id = " + cb.getManager().getId() + " where id = " + ca.getTemplate().getId());
            assertRejectedSql(em, "update CampaignResult set employee_id = " + cb.getTargets().getFirst().getTargetEmployee().getId() + " where id = " + ca.getTargets().getFirst().getId());
            assertRejectedSql(em, "update CampaignResult set employee_id = " + ca.getTargets().getFirst().getTargetEmployee().getId() + " where id = " + ca.getTargets().get(1).getId());
            assertRejectedSql(em, "update User set organization_id = null where id = " + ca.getManager().getId());
            assertRejectedSql(em, "update Campaign set organization_id = null where id = " + ca.getId());
            assertRejectedSql(em, "update PhishingTemplate set organization_id = null where id = " + ca.getTemplate().getId());
        }
    }
    @Test void userServicesAllowSameEmailAcrossOrganizationsAndUpdateByIdentity() {
        try (var fixture = new TwoOrganizationFixture(); var em = fixture.factory.createEntityManager()) {
            var orgA = em.createQuery("from Organization where code = 'a'", Organization.class).getSingleResult();
            var orgB = em.createQuery("from Organization where code = 'b'", Organization.class).getSingleResult();
            var repo = new phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUserRepository(
                    new phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork(fixture.factory));
            var clock = Clock.fixed(TwoOrganizationFixture.NOW, ZoneOffset.UTC);
            var a = new phishing_simulation.com.phishing_simulation_system.service.auth.UserManagementService(repo, new PasswordHasher(), clock, orgA);
            var b = new phishing_simulation.com.phishing_simulation_system.service.auth.UserManagementService(repo, new PasswordHasher(), clock, orgB);
            User ua = a.createUser("Same Person", "same@example.invalid", "password".toCharArray(), UserRole.EMPLOYEE, AccountStatus.ACTIVE);
            User ub = b.createUser("Same Person", "SAME@example.invalid", "password".toCharArray(), UserRole.EMPLOYEE, AccountStatus.ACTIVE);
            assertEquals(6, a.findUsers("", null, null).size());
            assertEquals(6, b.findUsers("", null, null).size());
            b.updateUser(ub, "Changed Person", "updated@example.invalid", null, UserRole.EMPLOYEE, AccountStatus.ACTIVE);
            assertEquals("same@example.invalid", repo.findById(ua.getId()).orElseThrow().getEmail());
            assertEquals("updated@example.invalid", repo.findById(ub.getId()).orElseThrow().getEmail());
            assertThrows(IllegalArgumentException.class, () -> a.deleteUser(ub));
            assertThrows(IllegalArgumentException.class, () -> a.updateUser(ub, "Foreign User", "foreign@example.invalid", null, UserRole.EMPLOYEE, AccountStatus.ACTIVE));
        }
    }
    private static void assertRejectedSql(EntityManager em, String sql) {
        assertThrows(RuntimeException.class, () -> {
            em.getTransaction().begin(); em.createNativeQuery(sql).executeUpdate(); em.getTransaction().commit();
        });
        if (em.getTransaction().isActive()) em.getTransaction().rollback();
        em.clear();
    }
    @Test
    @EnabledIfEnvironmentVariable(named = "MVP_MYSQL_TEST_ENABLED", matches = "true")
    void dedicatedMySqlMigratesTwiceValidatesAndSeedsWithoutReset() {
        verifyDedicatedDatabase("MVP_MYSQL_TEST_");
    }
    @Test
    @EnabledIfEnvironmentVariable(named = "MVP_MARIADB_TEST_ENABLED", matches = "true")
    void dedicatedMariaDbMigratesTwiceValidatesAndSeedsWithoutReset() {
        verifyDedicatedDatabase("MVP_MARIADB_TEST_");
    }
    static void verifyDedicatedDatabase(String prefix) {
        var settings = new MvpDatabaseSettings(System.getenv(prefix + "URL"), System.getenv(prefix + "USER"), System.getenv(prefix + "PASSWORD"));
        assertEquals(prefix.contains("MARIADB"), settings.isMariaDb(), "Match the JDBC scheme to the test server");
        settings.requireTestSchema();
        var migrations = MvpPersistence.migrations(settings);
        assertEquals(0, migrations.info().applied().length, "Supply an empty disposable schema; this test never resets databases");
        var previous = org.flywaydb.core.Flyway.configure()
                .dataSource(settings.connectionUrl(),settings.user(),settings.password())
                .locations("classpath:db/migration").cleanDisabled(true).baselineOnMigrate(false).target("9").load();
        assertEquals(9, previous.migrate().migrationsExecuted);
        try (var factory = MvpPersistence.validate(settings)) {
            new DemoSeeder(factory, Clock.fixed(TwoOrganizationFixture.NOW, ZoneOffset.UTC), new PasswordHasher())
                    .seed(TwoOrganizationFixture.SEED);
        }
        // Upgrade a populated existing schema and retain its seed identities/history.
        assertEquals(1, migrations.migrate().migrationsExecuted);
        assertEquals(10, migrations.info().applied().length);
        assertEquals(0, migrations.migrate().migrationsExecuted);
        migrations.validate();
        try (var factory = MvpPersistence.validate(settings)) {
            var seeder = new DemoSeeder(factory, Clock.fixed(TwoOrganizationFixture.NOW, ZoneOffset.UTC), new PasswordHasher());
            seeder.seed(TwoOrganizationFixture.SEED); seeder.seed(TwoOrganizationFixture.SEED);
            try (var em = factory.createEntityManager()) {
                assertEquals(10L, em.createQuery("select count(u) from User u", Long.class).getSingleResult());
                assertTrue(em.createQuery("from User", User.class).getResultList().stream().allMatch(User::canLogin));
                em.getTransaction().begin();
                var manager = em.createQuery("from User where seedKey = 'demo-a-manager'", User.class).getSingleResult();
                manager.setPasswordHash("preserve-existing-password");
                var campaign = em.createQuery("from Campaign where seedKey = 'demo-a-campaign-initial'", Campaign.class).getSingleResult();
                campaign.start();
                var result = campaign.getTargets().getFirst();
                result.markSent(campaign.getSchedule().getStartsAt());
                result.recordClicked(campaign.getSchedule().getStartsAt().plusSeconds(1));
                em.getTransaction().commit();
            }
            seeder.seed(TwoOrganizationFixture.SEED);
            try (var em = factory.createEntityManager()) {
                assertEquals("preserve-existing-password", em.createQuery("from User where seedKey = 'demo-a-manager'", User.class).getSingleResult().getPasswordHash());
                var campaign = em.createQuery("from Campaign where seedKey = 'demo-a-campaign-initial'", Campaign.class).getSingleResult();
                assertEquals(SimulationOutcome.FAILED, campaign.getTargets().getFirst().getOutcome());
                assertEquals(6L, em.createQuery("select count(r) from CampaignResult r", Long.class).getSingleResult());
            }
            verifyTenantConstraints(factory);
            var repository = new phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaOrganizationRepository(
                    new phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork(factory));
            var actors = new phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork(factory).read(em ->
                    em.createQuery("from User where seedKey in ('demo-a-manager','demo-b-manager') order by seedKey", User.class)
                            .getResultList().stream().map(phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext::from).toList());
            var a = actors.get(0); var b = actors.get(1);
            long foreign = repository.read(b.organizationId(), s -> s.findForManager(b.userId()).getFirst().getId());
            var before = TwoOrganizationFixture.snapshot(factory);
            var service = new phishing_simulation.com.phishing_simulation_system.service.campaign.SimulationAssignmentService(
                    repository,a,Clock.fixed(TwoOrganizationFixture.NOW,ZoneOffset.UTC));
            assertThrows(phishing_simulation.com.phishing_simulation_system.service.exception.ResourceNotFoundException.class,
                    () -> service.readCampaign(foreign));
            assertEquals(before,TwoOrganizationFixture.snapshot(factory));
            assertThrows(phishing_simulation.com.phishing_simulation_system.service.exception.ResourceNotFoundException.class,
                    () -> service.delete(foreign));
            assertEquals(before,TwoOrganizationFixture.snapshot(factory));
        }
    }
}
