// Task 48, step 1 (G3 plan): applies the pending Flyway migrations of app to the database in PROTRACK_DB_URL, as the
// application context would on start, and prints what ran. Run with the runtime classpath of app.
public class Migrate {
    public static void main(String[] args) {
        var flyway = org.flywaydb.core.Flyway.configure()
            .dataSource(System.getenv("PROTRACK_DB_URL"), System.getenv("PROTRACK_DB_USER"), System.getenv("PROTRACK_DB_PASSWORD"))
            .locations("classpath:db/migration")
            .load();
        for (var p : flyway.info().pending()) System.out.println("pending: " + p.getVersion() + " " + p.getDescription());
        var r = flyway.migrate();
        System.out.println("migrated " + r.migrationsExecuted + ", schema version " + r.targetSchemaVersion);
    }
}
