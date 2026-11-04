package phishing_simulation.com.phishing_simulation_system.backend.persistence;

import java.util.Map;
import java.util.regex.Pattern;

/**
 * Only dedicated MVP schemas are accepted. No legacy environment fallback.
 */
public record MvpDatabaseSettings(String url, String user, String password) {
    private static final Pattern URL = Pattern.compile("jdbc:(?:mysql|mariadb)://[a-zA-Z0-9.\\-]+(?::[0-9]+)?/(phishing_mvp|phishing_mvp_test_[a-z0-9_]+)(?:\\?[^#]*)?");

    public MvpDatabaseSettings {
        if (url == null || !URL.matcher(url).matches())
            throw new IllegalArgumentException("Use a dedicated phishing_mvp or phishing_mvp_test_* MySQL/MariaDB schema");
        // URL options can redirect connections, run SQL, or select alternate credentials. Keep them fixed in code.
        if (url.contains("?")) throw new IllegalArgumentException("JDBC URL options are not allowed");
        if (user == null || user.isBlank()) throw new IllegalArgumentException("MVP_DB_USER is required");
        password = password == null ? "" : password;
    }

    public static MvpDatabaseSettings from(Map<String, String> env) {
        return new MvpDatabaseSettings(env.getOrDefault("MVP_DB_URL", "jdbc:mariadb://localhost:3306/phishing_mvp"),
                env.get("MVP_DB_USER"), env.get("MVP_DB_PASSWORD"));
    }

    public boolean isMariaDb() {
        return url.startsWith("jdbc:mariadb:");
    }

    public String driverClass() {
        return isMariaDb() ? "org.mariadb.jdbc.Driver" : "com.mysql.cj.jdbc.Driver";
    }

    public String dialectClass() {
        return isMariaDb() ? "org.hibernate.dialect.MariaDBDialect" : "org.hibernate.dialect.MySQLDialect";
    }

    /**
     * Fixed driver timeouts bound a failed connection or stalled statement.
     */
    public String connectionUrl() {
        return url + "?connectTimeout=5000&socketTimeout=60000";
    }

    public void requireTestSchema() {
        if (!url.substring(url.lastIndexOf('/') + 1).startsWith("phishing_mvp_test_"))
            throw new IllegalArgumentException("Tests require a dedicated phishing_mvp_test_* schema");
    }

    @Override
    public String toString() {
        return "MvpDatabaseSettings[credentials redacted]";
    }
}
