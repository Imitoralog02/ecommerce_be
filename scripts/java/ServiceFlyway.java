import org.flywaydb.core.Flyway;

/** Maintenance only: validates/applies migrations without starting HTTP or workers. */
class ServiceFlyway {
    public static void main(String[] args) {
        if (args.length != 4) throw new IllegalArgumentException("Expected URL, username, migration directory and target");
        String password = System.getenv("NEORA_MIGRATION_PASSWORD");
        if (password == null || password.isBlank()) throw new IllegalStateException("Missing migration credential");
        var configuration = Flyway.configure().dataSource(args[0], args[1], password)
                .locations("filesystem:" + args[2]).schemas("public").defaultSchema("public")
                .cleanDisabled(true).validateOnMigrate(true);
        if (!args[3].equals("latest")) configuration.target(args[3]);
        var flyway = configuration.load();
        var result = flyway.migrate();
        // migrate already validates every applied checksum; a staged target may
        // deliberately leave later contract migrations pending.
        System.out.println("FLYWAY_OK migrations=" + result.migrationsExecuted + " target=" + result.targetSchemaVersion);
    }
}
