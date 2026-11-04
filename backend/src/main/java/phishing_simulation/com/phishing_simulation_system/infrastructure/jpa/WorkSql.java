package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import jakarta.persistence.EntityManager;
import org.hibernate.Session;
import java.sql.*;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

/** Small parameterized SQL adapter for the durable tables; shares the caller's JPA transaction. */
final class WorkSql {
    private WorkSql() {}
    private static void bind(PreparedStatement statement, Object[] values) throws SQLException {
        for (int i = 0; i < values.length; i++) {
            Object value = values[i];
            if (value instanceof Instant instant) statement.setTimestamp(i + 1, Timestamp.from(instant), Calendar.getInstance(TimeZone.getTimeZone("UTC")));
            else statement.setObject(i + 1, value);
        }
    }
    static int update(EntityManager em, String sql, Object... values) {
        return em.unwrap(Session.class).doReturningWork(c -> {
            try (var s = c.prepareStatement(sql)) { bind(s, values); return s.executeUpdate(); }
        });
    }
    static List<Map<String,Object>> rows(EntityManager em, String sql, Object... values) {
        return em.unwrap(Session.class).doReturningWork(c -> {
            try (var s = c.prepareStatement(sql)) {
                bind(s, values);
                try (var r = s.executeQuery()) {
                    List<Map<String,Object>> rows = new ArrayList<>();
                    while (r.next()) {
                        Map<String,Object> row = new HashMap<>();
                        for (int i = 1; i <= r.getMetaData().getColumnCount(); i++) {
                            Object value = r.getObject(i);
                            if (value instanceof Clob clob) value = clob.getSubString(1, Math.toIntExact(clob.length()));
                            if (value instanceof Timestamp) value = r.getTimestamp(i, Calendar.getInstance(TimeZone.getTimeZone("UTC"))).toInstant();
                            // Connector/J returns DATETIME as LocalDateTime; durable timestamps are stored in UTC.
                            if (value instanceof LocalDateTime dateTime) value = dateTime.toInstant(ZoneOffset.UTC);
                            row.put(r.getMetaData().getColumnLabel(i).toLowerCase(Locale.ROOT), value);
                        }
                        rows.add(row);
                    }
                    return rows;
                }
            }
        });
    }
}
