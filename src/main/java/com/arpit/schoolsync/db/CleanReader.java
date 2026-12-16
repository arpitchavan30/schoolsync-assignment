package com.arpit.schoolsync.db;

import com.arpit.schoolsync.domain.Column;
import com.arpit.schoolsync.json.DesignJson;
import com.arpit.schoolsync.tenant.TenantContext;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/** Reads clean tables and rejected values. Table names come from the {@code builds} registry, never from a request. */
@Repository
public class CleanReader {

    /** A completed build that can be read. */
    public record Target(int version, String table, List<Column> columns) {}

    public record RowPage(List<Map<String, Object>> rows, boolean hasMore) {}

    public record RejectedItem(String sourceFile, int sourceRow, String column, String value, String reason, long ord) {}

    private final NamedParameterJdbcTemplate jdbc;
    private final JsonMapper mapper;

    public CleanReader(NamedParameterJdbcTemplate jdbc, JsonMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    /**
     * The completed build to read. With a version: that version's build. Without: the active version if one
     * was activated, otherwise the highest built version. Resolved in one statement, so name and design agree.
     */
    public Optional<Target> resolve(String dataset, Integer version) {
        String versionTest = version != null ? ":v"
                : "COALESCE((SELECT active_version FROM active_versions WHERE tenant_id = :t AND dataset = :d), "
                        + "(SELECT MAX(version) FROM builds WHERE tenant_id = :t AND dataset = :d))";
        MapSqlParameterSource p = new MapSqlParameterSource()
                .addValue("t", TenantContext.require()).addValue("d", dataset);
        if (version != null) {
            p.addValue("v", version);
        }
        return jdbc.query("SELECT b.version, b.table_name, v.columns::text AS columns FROM builds b "
                + "JOIN dataset_versions v ON v.tenant_id = b.tenant_id AND v.dataset = b.dataset AND v.version = b.version "
                + "WHERE b.tenant_id = :t AND b.dataset = :d AND b.version = " + versionTest, p, (rs, n) -> {
                    List<String> problems = new ArrayList<>();
                    List<Column> cols = DesignJson.parseColumns(mapper.readTree(rs.getString("columns")), problems);
                    return new Target(rs.getInt("version"), rs.getString("table_name"), cols);
                }).stream().findFirst();
    }

    /** Up to {@code limit + 1} rows after the cursor, ordered by (source_file, source_row). */
    public RowPage rows(Target t, String afterFile, Integer afterRow, int limit) {
        StringBuilder sql = new StringBuilder("SELECT source_file, source_row");
        for (Column c : t.columns()) {
            sql.append(", ").append(Sql.ident(c.meaning()));
        }
        sql.append(" FROM ").append(Sql.cleanTable(t.table()));
        MapSqlParameterSource p = new MapSqlParameterSource().addValue("lim", limit + 1);
        if (afterFile != null) {
            sql.append(" WHERE (source_file, source_row) > (:f, :r)");
            p.addValue("f", afterFile).addValue("r", afterRow);
        }
        sql.append(" ORDER BY source_file, source_row LIMIT :lim");
        List<Map<String, Object>> rows = jdbc.query(sql.toString(), p, (rs, n) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("source_file", rs.getString(1));
            row.put("source_row", rs.getInt(2));
            for (int i = 0; i < t.columns().size(); i++) {
                Column c = t.columns().get(i);
                int idx = 3 + i;
                Object value = switch (c.type()) {
                    case TEXT -> rs.getString(idx);
                    case INTEGER -> {
                        long v = rs.getLong(idx);
                        yield rs.wasNull() ? null : (Object) v;
                    }
                    case DECIMAL -> {
                        BigDecimal v = rs.getBigDecimal(idx);
                        yield v;
                    }
                    case DATE -> {
                        LocalDate d = rs.getObject(idx, LocalDate.class);
                        yield d == null ? null : d.toString();
                    }
                    case BOOLEAN -> {
                        boolean v = rs.getBoolean(idx);
                        yield rs.wasNull() ? null : (Object) v;
                    }
                };
                row.put(c.meaning(), value);
            }
            return row;
        });
        boolean more = rows.size() > limit;
        return new RowPage(more ? rows.subList(0, limit) : rows, more);
    }

    /** Up to {@code limit + 1} rejected values after position {@code afterOrd}, in their stored order. */
    public List<RejectedItem> rejected(String dataset, int version, long afterOrd, int limit) {
        return jdbc.query("SELECT source_file, source_row, column_name, value, reason, ord FROM rejected_values "
                        + "WHERE tenant_id = :t AND dataset = :d AND version = :v AND ord > :after ORDER BY ord LIMIT :lim",
                Map.of("t", TenantContext.require(), "d", dataset, "v", version, "after", afterOrd, "lim", limit + 1),
                (rs, n) -> new RejectedItem(rs.getString("source_file"), rs.getInt("source_row"),
                        rs.getString("column_name"), rs.getString("value"), rs.getString("reason"), rs.getLong("ord")));
    }

    public record JoinStats(long leftRows, long rightRows, boolean leftUnique, boolean rightUnique,
            long leftWithValue, long matched, boolean doubleCounts) {}

    /** All join numbers in one set-based query. Empty (NULL) values never match. */
    public JoinStats joinStats(Target left, Column leftCol, Target right, Column rightCol) {
        String lt = Sql.cleanTable(left.table());
        String rt = Sql.cleanTable(right.table());
        String lc = Sql.ident(leftCol.meaning());
        String rc = Sql.ident(rightCol.meaning());
        String sql = "WITH lg AS (SELECT " + lc + " AS v, count(*) AS c FROM " + lt + " WHERE " + lc
                + " IS NOT NULL GROUP BY " + lc + "), "
                + "r AS (SELECT " + rc + " AS v, count(*) AS c FROM " + rt + " WHERE " + rc + " IS NOT NULL GROUP BY " + rc + ") "
                + "SELECT (SELECT count(*) FROM " + lt + ") AS left_rows, (SELECT count(*) FROM " + rt + ") AS right_rows, "
                + "(SELECT COALESCE(bool_and(c = 1), true) FROM lg) AS left_unique, "
                + "(SELECT COALESCE(bool_and(c = 1), true) FROM r) AS right_unique, "
                + "(SELECT COALESCE(sum(c), 0)::bigint FROM lg) AS left_with_value, "
                + "(SELECT COALESCE(sum(lg.c) FILTER (WHERE r.v IS NOT NULL), 0)::bigint FROM lg LEFT JOIN r ON r.v = lg.v) AS matched, "
                + "(SELECT COALESCE(bool_or(r.c > 1), false) FROM lg JOIN r ON r.v = lg.v) AS double_counts";
        return jdbc.queryForObject(sql, Map.of(), (rs, n) -> new JoinStats(rs.getLong("left_rows"),
                rs.getLong("right_rows"), rs.getBoolean("left_unique"), rs.getBoolean("right_unique"),
                rs.getLong("left_with_value"), rs.getLong("matched"), rs.getBoolean("double_counts")));
    }
}
