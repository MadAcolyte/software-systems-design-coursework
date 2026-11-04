package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import phishing_simulation.com.phishing_simulation_system.backend.persistence.MvpDatabaseSettings;
import phishing_simulation.com.phishing_simulation_system.backend.persistence.MvpPersistence;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;

/** Read-only MySQL gate; uses MVP_DB_* and requires an already migrated schema. */
@EnabledIfEnvironmentVariable(named = "MVP_MYSQL_SQL_TEST_ENABLED", matches = "true")
class WorkSqlMySqlTest {
    @Test void mysqlDateTimeIsReadAsUtcInstantWithMicroseconds() {
        var settings = MvpDatabaseSettings.from(System.getenv());
        assertFalse(settings.isMariaDb(), "This gate verifies MySQL Connector/J DATETIME mapping");
        try (var factory = MvpPersistence.validate(settings)) {
            var tx = new JpaUnitOfWork(factory);
            var row = tx.read(em -> WorkSql.rows(em,
                    "select cast('2026-10-23 15:43:09.823710' as datetime(6)) as created_at, "
                    + "cast(null as datetime(6)) as sent_at").getFirst());
            assertEquals(Instant.parse("2026-10-23T15:43:09.823710Z"), row.get("created_at"));
            assertNull(row.get("sent_at"));
        }
    }
}
