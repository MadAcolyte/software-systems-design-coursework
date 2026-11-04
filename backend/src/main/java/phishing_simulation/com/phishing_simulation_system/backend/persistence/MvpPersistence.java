package phishing_simulation.com.phishing_simulation_system.backend.persistence;

import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Persistence;
import org.flywaydb.core.Flyway;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Map;

public final class MvpPersistence {
    private MvpPersistence() {
    }

    public static Flyway migrations(MvpDatabaseSettings settings) {
        verifyServer(settings);
        return Flyway.configure().dataSource(settings.connectionUrl(), settings.user(), settings.password())
                .locations("classpath:db/migration").cleanDisabled(true).baselineOnMigrate(false)
                .validateOnMigrate(true).load();
    }

    public static EntityManagerFactory open(MvpDatabaseSettings settings) {
        migrations(settings).migrate();
        return validate(settings);
    }

    public static EntityManagerFactory validate(MvpDatabaseSettings settings) {
        verifyServer(settings);
        return Persistence.createEntityManagerFactory("MvpSimulation", Map.of(
                "jakarta.persistence.jdbc.driver", settings.driverClass(),
                "jakarta.persistence.jdbc.url", settings.connectionUrl(),
                "hibernate.dialect", settings.dialectClass(),
                "jakarta.persistence.jdbc.user", settings.user(),
                "jakarta.persistence.jdbc.password", settings.password(),
                "hibernate.hbm2ddl.auto", "validate",
                "hibernate.jdbc.time_zone", "UTC"));
    }

    /**
     * Read metadata before any migration DDL; wrong drivers must not disguise old MariaDB as MySQL.
     */
    private static void verifyServer(MvpDatabaseSettings settings) {
        try (var connection = DriverManager.getConnection(settings.connectionUrl(), settings.user(), settings.password())) {
            var metadata = connection.getMetaData();
            boolean maria = (metadata.getDatabaseProductName() + " " + metadata.getDatabaseProductVersion())
                    .toLowerCase(Locale.ROOT).contains("mariadb");
            if (maria != settings.isMariaDb())
                throw new IllegalArgumentException("Use jdbc:mariadb for MariaDB and jdbc:mysql for MySQL");
            int major = metadata.getDatabaseMajorVersion();
            int minor = metadata.getDatabaseMinorVersion();
            if (maria && (major < 10 || major == 10 && minor < 6))
                throw new IllegalArgumentException("MariaDB 10.6 or newer is required by Hibernate 7.4");
            if (!maria && major < 8) throw new IllegalArgumentException("MySQL 8.0.16 or newer is required");
            if (!maria && major == 8 && minor == 0) {
                String[] version = metadata.getDatabaseProductVersion().split("[.-]");
                if (version.length < 3 || Integer.parseInt(version[2]) < 16)
                    throw new IllegalArgumentException("MySQL 8.0.16 or newer is required for CHECK constraints");
            }
        } catch (SQLException failure) {
            throw new IllegalStateException("Cannot connect to the dedicated MVP database", failure);
        }
    }
}
