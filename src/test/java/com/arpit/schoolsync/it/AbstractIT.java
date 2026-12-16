package com.arpit.schoolsync.it;

import com.arpit.schoolsync.db.TestDb;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Starts the real service on a random port against TEST_DATABASE_URL, loaded with the real seed data.
 * Subclasses call {@link #prepare(int)} to choose term 1 or term 2 data.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
abstract class AbstractIT {

    static final String GV = "green_valley";
    static final String SR = "sunrise";

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("DATABASE_URL", TestDb::rawUrl);
    }

    private static int generation = -1;
    private static final Map<String, Integer> VERSIONS = new HashMap<>();
    private static final Map<String, JsonNode> BUILDS = new HashMap<>();

    /** Loads the seed data of the given term (only reloading when the term changes). */
    static void prepare(int term) throws Exception {
        int g = TestDb.prepare(term);
        if (g != generation) {
            generation = g;
            VERSIONS.clear();
            BUILDS.clear();
        }
    }

    Api api(String tenant) {
        return new Api(port, tenant, Api.keys().get(tenant));
    }

    Api apiWithKey(String tenant, String key) {
        return new Api(port, tenant, key);
    }

    /** The term 1 design of a seed table, saved the way a person would approve it (safe to call again). */
    int term1Version(String tenant, String dataset) {
        return VERSIONS.computeIfAbsent(tenant + "/" + dataset, k -> {
            Api api = api(tenant);
            JsonNode res = api.suggest(dataset, Suggestions.load(1, tenant, dataset));
            if (res.get("decision").stringValue().equals("needs_review")) {
                res = api.approve(res.get("suggestion_id").stringValue(), Suggestions.term1Fixes(tenant, dataset));
            }
            if (!res.get("decision").stringValue().equals("approved")) {
                throw new AssertionError(res.toString());
            }
            return res.get("version").intValue();
        });
    }

    /** Builds the term 1 version of a seed table once and returns its version and job. */
    record Built(int version, JsonNode job) {}

    Built built(String tenant, String dataset) {
        int v = term1Version(tenant, dataset);
        JsonNode job = BUILDS.computeIfAbsent(tenant + "/" + dataset, k -> api(tenant).build(dataset, v));
        return new Built(v, job);
    }

    // ---- raw data of our own, like make_dataset() in kit.py -----------------------------------------------

    /** Inserts raw rows for a new dataset (rows are maps; row numbers start at 1) and returns its name. */
    String makeDataset(String tenant, List<Map<String, String>> rows) throws Exception {
        String name = "zz_t_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        addRows(tenant, name, "test.csv", 1, rows);
        return name;
    }

    void addRows(String tenant, String dataset, String file, int firstRow, List<Map<String, String>> rows) throws Exception {
        try (Connection c = TestDb.dataSource().getConnection();
             PreparedStatement ps = c.prepareStatement("INSERT INTO raw_records (tenant_id, dataset, source_file, "
                     + "source_row, row_data) VALUES (?, ?, ?, ?, CAST(? AS jsonb))")) {
            int n = firstRow;
            for (Map<String, String> row : rows) {
                ps.setString(1, tenant);
                ps.setString(2, dataset);
                ps.setString(3, file);
                ps.setInt(4, n++);
                ps.setString(5, Api.MAPPER.writeValueAsString(row));
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    long countRaw(String tenant, String dataset) throws Exception {
        try (Connection c = TestDb.dataSource().getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT count(*) FROM raw_records WHERE tenant_id = ? AND dataset = ?")) {
            ps.setString(1, tenant);
            ps.setString(2, dataset);
            var rs = ps.executeQuery();
            rs.next();
            return rs.getLong(1);
        }
    }

    static void closeQuietly(HikariDataSource ds) {
        if (ds != null) {
            ds.close();
        }
    }
}
