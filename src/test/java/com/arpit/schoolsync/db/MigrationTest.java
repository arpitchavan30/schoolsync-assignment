package com.arpit.schoolsync.db;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MigrationTest {

    private static final List<String> TABLES = List.of(
            "raw_records", "suggestions", "dataset_versions", "build_jobs", "builds", "rejected_values");

    @BeforeEach
    void emptyDatabase() throws SQLException {
        TestDb.resetMigrationSchema();
    }

    @Test
    void createsEveryTableOnAnEmptyDatabase() throws SQLException {
        TestDb.migrate(TestDb.migrationDataSource());
        for (String t : TABLES) {
            assertEquals(1, count("select count(*) from information_schema.tables where table_schema='migration_check' and table_name='" + t + "'"), t);
        }
    }

    @Test
    void migratingTwiceChangesNothing() {
        TestDb.migrate(TestDb.migrationDataSource());
        TestDb.migrate(TestDb.migrationDataSource());
    }

    @Test
    void worksWhenTheSeedLoaderAlreadyCreatedRawRecords() throws SQLException {
        try (Connection c = TestDb.migrationDataSource().getConnection(); Statement st = c.createStatement()) {
            st.execute("CREATE TABLE raw_records (id BIGSERIAL PRIMARY KEY, tenant_id TEXT NOT NULL, dataset TEXT NOT NULL,"
                    + " source_file TEXT NOT NULL, source_row INTEGER NOT NULL, row_data JSONB NOT NULL,"
                    + " received_at TIMESTAMPTZ NOT NULL DEFAULT now())");
        }
        TestDb.migrate(TestDb.migrationDataSource());
        assertEquals(1, count("select count(*) from information_schema.tables where table_schema='migration_check' and table_name='suggestions'"));
    }

    private static int count(String sql) throws SQLException {
        try (Connection c = TestDb.migrationDataSource().getConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        }
    }
}
