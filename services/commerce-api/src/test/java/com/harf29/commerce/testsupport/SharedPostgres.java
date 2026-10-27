package com.harf29.commerce.testsupport;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * The single PostgreSQL server every integration test of this JVM talks to (8. tur: test speed).
 *
 * <p>By default one {@code postgres:18.6-alpine} Testcontainers container is started lazily on the first
 * Spring context and reused by the whole run (Ryuk removes it when the JVM ends). When the environment variable
 * {@code TEST_EXTERNAL_POSTGRES_URL} (or system property {@code test.external.postgres.url}) is set, no container is
 * started and that server is used instead; credentials come from {@code TEST_EXTERNAL_POSTGRES_USERNAME} /
 * {@code TEST_EXTERNAL_POSTGRES_PASSWORD} (default {@code commerce}/{@code commerce}). That role needs
 * {@code CREATEDB}; the server must be a throwaway because tests write to it.
 *
 * <p>Isolation: the schema is migrated once into a template database; every Spring test context then gets its own
 * database cloned from that template ({@code create database ... template ...}, tens of milliseconds). A context
 * therefore starts from the same pristine, fully migrated state a fresh container used to give, with Flyway only
 * validating, and no class can see another class's rows, however the classes are ordered or cached.
 */
public final class SharedPostgres {
    public static final String IMAGE = "postgres:18.6-alpine";
    private static PostgreSQLContainer container;
    private static Server base;
    private static String templateName;
    private static final List<String> created = new ArrayList<>();
    private static boolean hookInstalled;

    private SharedPostgres() {}

    /** Connection data of one database on the shared server. */
    public record Server(String jdbcUrl, String username, String password) {
        Server withDatabase(String name) {
            int slash = jdbcUrl.indexOf('/', "jdbc:postgresql://".length());
            int query = jdbcUrl.indexOf('?', slash);
            return new Server(jdbcUrl.substring(0, slash + 1) + name + (query < 0 ? "" : jdbcUrl.substring(query)), username, password);
        }
    }

    private static String setting(String env, String property) {
        String value = System.getenv(env);
        if (value == null || value.isBlank()) value = System.getProperty(property);
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** True when an external server replaces the Testcontainers container. */
    public static boolean isExternal() {
        return setting("TEST_EXTERNAL_POSTGRES_URL", "test.external.postgres.url") != null;
    }

    /** The server's default (maintenance) database; a scratch space for tests that manage their own schemas. */
    public static synchronized Server shared() {
        if (base != null) return base;
        String external = setting("TEST_EXTERNAL_POSTGRES_URL", "test.external.postgres.url");
        if (external != null) {
            String user = setting("TEST_EXTERNAL_POSTGRES_USERNAME", "test.external.postgres.username");
            String password = setting("TEST_EXTERNAL_POSTGRES_PASSWORD", "test.external.postgres.password");
            base = new Server(external, user == null ? "commerce" : user, password == null ? "commerce" : password);
        } else {
            container = new PostgreSQLContainer(IMAGE);
            container.start();
            base = new Server(container.getJdbcUrl(), container.getUsername(), container.getPassword());
        }
        return base;
    }

    /** A new database holding the fully migrated, otherwise empty schema, for one Spring context. */
    public static synchronized Server newMigratedDatabase() {
        Server server = shared();
        installCleanupHook();
        if (templateName == null) {
            String name = "harf_tpl_" + suffix();
            execute(server, "create database " + name);
            created.add(name);
            Server template = server.withDatabase(name);
            Flyway.configure().dataSource(template.jdbcUrl(), template.username(), template.password()).load().migrate();
            templateName = name;
        }
        String name = "harf_t_" + suffix();
        execute(server, "create database " + name + " template " + templateName);
        created.add(name);
        return server.withDatabase(name);
    }

    private static String suffix() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private static void execute(Server server, String sql) {
        try (Connection connection = DriverManager.getConnection(server.jdbcUrl(), server.username(), server.password());
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        } catch (SQLException exception) {
            throw new IllegalStateException("Test database statement failed: " + sql, exception);
        }
    }

    /** Leaves an external server as it was found; the Testcontainers server just disappears. */
    private static void installCleanupHook() {
        if (hookInstalled) return;
        hookInstalled = true;
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (container != null || base == null) return;
            List<String> names;
            synchronized (SharedPostgres.class) {
                names = new ArrayList<>(created);
            }
            for (String name : names) {
                try {
                    execute(base, "drop database if exists " + name + " with (force)");
                } catch (RuntimeException ignored) {
                    // best effort
                }
            }
        }, "shared-postgres-cleanup"));
    }

    public static String jdbcUrl() { return shared().jdbcUrl(); }
    public static String username() { return shared().username(); }
    public static String password() { return shared().password(); }
}
