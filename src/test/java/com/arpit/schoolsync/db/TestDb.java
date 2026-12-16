package com.arpit.schoolsync.db;

import com.arpit.schoolsync.config.DatabaseUrl;
import com.arpit.schoolsync.seed.SeedLoader;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;

/** A real PostgreSQL for tests, taken from TEST_DATABASE_URL. Fails loudly when it is not set. */
public final class TestDb {

    private static DataSource shared;
    private static DataSource migrationShared;
    private static int seededTerm = 0;
    private static int generation = 0;

    private TestDb() {}

    /** An environment variable, falling back to the git-ignored .env file so the IDE can run the tests too. */
    static String setting(String name) {
        String v = System.getenv(name);
        if (v != null && !v.isBlank()) {
            return v;
        }
        try {
            for (String line : java.nio.file.Files.readAllLines(java.nio.file.Path.of(".env"))) {
                if (line.startsWith(name + "=")) {
                    return line.substring(name.length() + 1).trim();
                }
            }
        } catch (java.io.IOException ignored) {
            // no .env file: fall through
        }
        return null;
    }

    /** The raw TEST_DATABASE_URL, checked to be a different database from the one the service normally uses. */
    public static String rawUrl() {
        String raw = setting("TEST_DATABASE_URL");
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException(
                    "TEST_DATABASE_URL is not set. Point it at an empty scratch database (see .env.example).");
        }
        if (raw.trim().equals(setting("DATABASE_URL"))) {
            throw new IllegalStateException("TEST_DATABASE_URL must not equal DATABASE_URL: tests wipe the schema.");
        }
        return raw.trim();
    }

    private static DataSource build(String jdbcUrl, DatabaseUrl url) {
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(jdbcUrl);
        cfg.setUsername(url.username());
        cfg.setPassword(url.password());
        cfg.setMaximumPoolSize(4);
        return new HikariDataSource(cfg);
    }

    public static synchronized DataSource dataSource() {
        if (shared == null) {
            DatabaseUrl url = DatabaseUrl.parse(rawUrl());
            shared = build(url.jdbcUrl(), url);
        }
        return shared;
    }

    /** A data source whose default schema is migration_check, so migration tests never touch the seeded data. */
    public static synchronized DataSource migrationDataSource() {
        if (migrationShared == null) {
            DatabaseUrl url = DatabaseUrl.parse(rawUrl());
            String sep = url.jdbcUrl().contains("?") ? "&" : "?";
            migrationShared = build(url.jdbcUrl() + sep + "currentSchema=migration_check", url);
        }
        return migrationShared;
    }

    /** Drops everything in the public schema. Only ever runs against TEST_DATABASE_URL. */
    public static void wipe() throws SQLException {
        try (Connection c = dataSource().getConnection(); Statement st = c.createStatement()) {
            st.execute("DROP SCHEMA public CASCADE");
            st.execute("CREATE SCHEMA public");
        }
    }

    /** Empties and recreates the scratch schema used by the migration tests. */
    public static void resetMigrationSchema() throws SQLException {
        try (Connection c = dataSource().getConnection(); Statement st = c.createStatement()) {
            st.execute("DROP SCHEMA IF EXISTS migration_check CASCADE");
            st.execute("CREATE SCHEMA migration_check");
        }
    }

    public static void migrate() {
        migrate(dataSource());
    }

    public static void migrate(DataSource ds) {
        Flyway.configure().dataSource(ds).locations("classpath:db/migration")
                .baselineOnMigrate(true).baselineVersion("0").load().migrate();
    }

    /** Adds the term 2 files on top of whatever is loaded (term 1 versions made earlier stay). */
    public static synchronized void addTerm2() throws Exception {
        new SeedLoader(dataSource()).load(Path.of("seed"), 2);
        seededTerm = 2;
    }

    /**
     * Makes the public schema hold the migrated tables plus the seed data of the given term (1 or 2), wiping
     * and reloading only when a different state is needed. Returns a number that changes whenever data is reset.
     */
    public static synchronized int prepare(int term) throws Exception {
        if (seededTerm != term) {
            wipe();
            migrate();
            SeedLoader loader = new SeedLoader(dataSource());
            loader.load(Path.of("seed"), 1);
            if (term == 2) {
                loader.load(Path.of("seed"), 2);
            }
            seededTerm = term;
            generation++;
        }
        return generation;
    }
}
