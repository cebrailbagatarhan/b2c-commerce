import java.util.Arrays;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;

/**
 * Runs the application's own Flyway migrations (classpath:db/migration, same defaults as Spring Boot) against one
 * database, without starting the application. Launched by migration-dry-run.sh with the unpacked commerce-api jar on
 * the class path:  java -cp "BOOT-INF/classes:BOOT-INF/lib/*" FlywayMigrate.java URL USER   (password: PGPASSWORD).
 * Prints migration versions and counts only.
 */
public final class FlywayMigrate {
    private FlywayMigrate() {}

    public static void main(String[] args) {
        if (args.length < 2) {
            System.err.println("Usage: FlywayMigrate <jdbc-url> <user>   (password from PGPASSWORD)");
            System.exit(2);
        }
        String password = System.getenv().getOrDefault("PGPASSWORD", "");
        Flyway flyway = Flyway.configure().dataSource(args[0], args[1], password).load();
        MigrationInfo[] pending = flyway.info().pending();
        System.out.println("Pending migrations: " + pending.length
            + (pending.length == 0 ? "" : " (" + pending[0].getVersion() + " .. " + pending[pending.length - 1].getVersion() + ")"));
        if (Arrays.stream(flyway.info().all()).anyMatch(m -> m.getState().isFailed())) {
            System.err.println("The restored schema history contains a failed migration; fix it before releasing.");
            System.exit(1);
        }
        var result = flyway.migrate();
        System.out.println("Applied " + result.migrationsExecuted + " migration(s); schema now at version "
            + result.targetSchemaVersion + ".");
    }
}
