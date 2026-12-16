package com.arpit.schoolsync.db;

import com.arpit.schoolsync.domain.Casting;
import com.arpit.schoolsync.domain.Column;
import com.arpit.schoolsync.tenant.TenantContext;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Builds a typed clean table from the raw rows, entirely inside the database with set-based SQL.
 *
 * <p>The build runs in the caller's transaction, "to the side": a brand-new table (clean_&lt;n&gt;) is filled and
 * only then registered in {@code builds}. Readers look the table up in {@code builds}, so until the commit they
 * see the previous complete build, and after it the new one, never a half-built table.
 */
@Repository
public class CleanTables {

    public record BuildResult(long received, long loaded, long rejected) {}

    /** Replaced tables are dropped after this long, so a reader that already found the old name is not cut off. */
    private static final String RETIRE_AFTER = "60 seconds";

    private final NamedParameterJdbcTemplate jdbc;
    private final JdbcTemplate plain;

    public CleanTables(NamedParameterJdbcTemplate jdbc, JdbcTemplate plain) {
        this.jdbc = jdbc;
        this.plain = plain;
    }

    /** Must run inside a transaction. */
    public BuildResult build(String dataset, int version, List<Column> columns, java.util.UUID jobId, JobStore jobs) {
        String tenant = TenantContext.require();
        int n = columns.size();

        // Only one build of a version at a time; a second waits, then replaces the first.
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(:k, 0))::text",
                Map.of("k", "build/" + tenant + "/" + dataset + "/" + version), String.class);

        long id = jdbc.queryForObject("SELECT nextval('clean_table_seq')", Map.of(), Long.class);
        String clean = "clean_" + id;
        String stage = "ss_stage_" + id;
        String good = "ss_good_" + id;
        String cleanQ = Sql.cleanTable(clean);

        // ---- 1. Read every raw row once and convert every value (typed value + a problem code per column). ----
        MapSqlParameterSource p = new MapSqlParameterSource()
                .addValue("tenant", tenant).addValue("dataset", dataset).addValue("ws", Casting.WHITESPACE);
        StringBuilder l1 = new StringBuilder("SELECT source_file, source_row");
        StringBuilder l2 = new StringBuilder("SELECT source_file, source_row");
        StringBuilder l3 = new StringBuilder("SELECT source_file, source_row");
        StringBuilder l4 = new StringBuilder("SELECT source_file, source_row");
        StringBuilder out = new StringBuilder("SELECT source_file, source_row");
        for (int i = 0; i < n; i++) {
            Column c = columns.get(i);
            p.addValue("k" + i, c.sourceName()); // the client's column name: a bound value, never SQL text
            l1.append(", row_data ->> :k").append(i).append(" AS o").append(i);
            l2.append(", o").append(i).append(", btrim(o").append(i).append(", :ws) AS t").append(i);
            String emptyTest = "t" + i + " IS NULL OR t" + i + " = ''";
            if (!c.emptySet().isEmpty()) {
                p.addValue("e" + i, c.emptySet().toArray(new String[0]));
                emptyTest += " OR t" + i + " = ANY(:e" + i + ")";
            }
            l3.append(", o").append(i).append(", CASE WHEN ").append(emptyTest).append(" THEN NULL ELSE t").append(i)
                    .append(" END AS v").append(i);
            l4.append(", o").append(i).append(", v").append(i).append(", ").append(SqlCasts.typed(c, "v" + i))
                    .append(" AS c").append(i);
            out.append(", o").append(i).append(", c").append(i).append(", CASE WHEN v").append(i)
                    .append(" IS NULL THEN ").append(c.required() ? 2 : 0).append(" WHEN c").append(i)
                    .append(" IS NULL THEN 1 ELSE 0 END AS p").append(i);
        }
        String stageSql = "CREATE TEMP TABLE " + Sql.ident(stage) + " ON COMMIT DROP AS " + out
                + " FROM (" + l4 + " FROM (" + l3 + " FROM (" + l2 + " FROM (" + l1
                + " FROM raw_records WHERE tenant_id = :tenant AND dataset = :dataset) a) b) c) d";
        jdbc.update(stageSql, p);

        long received = plain.queryForObject("SELECT count(*) FROM " + Sql.ident(stage), Long.class);

        // ---- 2. Rows with no problem; among them the lowest (file,row) keeps a repeated ID. ----
        List<String> idCols = new ArrayList<>();
        StringBuilder noProblem = new StringBuilder();
        StringBuilder values = new StringBuilder();
        for (int i = 0; i < n; i++) {
            noProblem.append(i == 0 ? "" : " AND ").append("p").append(i).append(" = 0");
            values.append(", c").append(i);
            if (columns.get(i).partOfId()) {
                idCols.add("c" + i);
            }
        }
        String rn = idCols.isEmpty() ? "1"
                : "row_number() OVER (PARTITION BY " + String.join(", ", idCols)
                        + " ORDER BY source_file COLLATE \"C\", source_row)";
        plain.execute("CREATE TEMP TABLE " + Sql.ident(good) + " ON COMMIT DROP AS SELECT source_file, source_row"
                + values + ", " + rn + " AS rn FROM " + Sql.ident(stage) + " WHERE " + noProblem);

        // ---- 3. The clean table: created beside the live one, filled, indexed. ----
        StringBuilder ddl = new StringBuilder("CREATE TABLE " + cleanQ + " (source_file text COLLATE \"C\" NOT NULL, "
                + "source_row integer NOT NULL");
        StringBuilder names = new StringBuilder("source_file, source_row");
        for (Column c : columns) {
            ddl.append(", ").append(Sql.ident(c.meaning())).append(' ').append(SqlCasts.pgType(c));
            names.append(", ").append(Sql.ident(c.meaning()));
        }
        plain.execute(ddl.append(")").toString());
        long loaded = plain.update("INSERT INTO " + cleanQ + " (" + names + ") SELECT source_file, source_row" + values
                + " FROM " + Sql.ident(good) + " WHERE rn = 1 ORDER BY source_file COLLATE \"C\", source_row");
        plain.execute("CREATE INDEX " + Sql.ident(clean + "_page") + " ON " + cleanQ + " (source_file, source_row)");

        // ---- 4. Every rejected value, with the reason. Replaces the previous build's rejects atomically. ----
        MapSqlParameterSource rp = new MapSqlParameterSource()
                .addValue("tenant", tenant).addValue("dataset", dataset).addValue("version", version);
        StringBuilder rejected = new StringBuilder();
        for (int i = 0; i < n; i++) {
            rp.addValue("n" + i, columns.get(i).sourceName());
            rejected.append("SELECT source_file, source_row, CAST(:n").append(i).append(" AS text) AS column_name, o")
                    .append(i).append(" AS value, CASE p").append(i)
                    .append(" WHEN 1 THEN 'cannot_convert' ELSE 'empty_not_allowed' END AS reason FROM ")
                    .append(Sql.ident(stage)).append(" WHERE p").append(i).append(" > 0 UNION ALL ");
        }
        rejected.append("SELECT source_file, source_row, CAST(NULL AS text), CAST(NULL AS text), 'duplicate_id' FROM ")
                .append(Sql.ident(good)).append(" WHERE rn > 1");
        jdbc.update("DELETE FROM rejected_values WHERE tenant_id = :tenant AND dataset = :dataset AND version = :version", rp);
        jdbc.update("INSERT INTO rejected_values (tenant_id, dataset, version, source_file, source_row, column_name, "
                + "value, reason, ord) SELECT :tenant, :dataset, :version, source_file, source_row, column_name, value, "
                + "reason, row_number() OVER (ORDER BY source_file COLLATE \"C\", source_row, "
                + "column_name COLLATE \"C\" NULLS FIRST) FROM (" + rejected + ") r", rp);

        // ---- 5. Swap in: register the new table; the old one is retired, not dropped under a reader. ----
        Map<String, Object> key = Map.of("t", tenant, "d", dataset, "v", version);
        List<String> old = jdbc.queryForList(
                "SELECT table_name FROM builds WHERE tenant_id = :t AND dataset = :d AND version = :v FOR UPDATE",
                key, String.class);
        long rejectedRows = received - loaded;
        Map<String, Object> reg = new HashMap<>(key);
        reg.put("table", clean);
        reg.put("loaded", loaded);
        reg.put("rejected", rejectedRows);
        jdbc.update("INSERT INTO builds (tenant_id, dataset, version, table_name, rows_loaded, rows_rejected) "
                + "VALUES (:t, :d, :v, :table, :loaded, :rejected) ON CONFLICT (tenant_id, dataset, version) "
                + "DO UPDATE SET table_name = :table, rows_loaded = :loaded, rows_rejected = :rejected, "
                + "completed_at = now()", reg);
        for (String oldTable : old) {
            plain.update("INSERT INTO retired_tables (table_name) VALUES (?) ON CONFLICT DO NOTHING", oldTable);
        }
        jobs.markSucceeded(jobId, received, loaded, rejectedRows);
        return new BuildResult(received, loaded, rejectedRows);
    }

    /** Drops clean tables that were replaced more than a minute ago. Safe to call at any time. */
    public int dropRetired() {
        List<String> names = plain.queryForList("SELECT table_name FROM retired_tables WHERE retired_at < now() - interval '"
                + RETIRE_AFTER + "'", String.class);
        for (String name : names) {
            plain.execute("DROP TABLE IF EXISTS " + Sql.cleanTable(name));
            plain.update("DELETE FROM retired_tables WHERE table_name = ?", name);
        }
        return names.size();
    }
}
