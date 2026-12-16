package com.arpit.schoolsync.db;

import com.arpit.schoolsync.domain.ChangeType;
import com.arpit.schoolsync.domain.Column;
import com.arpit.schoolsync.domain.Design;
import com.arpit.schoolsync.json.DesignJson;
import com.arpit.schoolsync.tenant.TenantContext;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/** Saved, immutable, numbered table designs. */
@Repository
public class VersionStore {

    public record VersionRow(int version, List<Column> columns, ChangeType changeType, OffsetDateTime createdAt) {}

    private final NamedParameterJdbcTemplate jdbc;
    private final JsonMapper mapper;

    public VersionStore(NamedParameterJdbcTemplate jdbc, JsonMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    private RowMapper<VersionRow> rowMapper() {
        return (rs, n) -> {
            List<String> problems = new ArrayList<>();
            List<Column> cols = DesignJson.parseColumns(mapper.readTree(rs.getString("columns")), problems);
            if (!problems.isEmpty()) {
                throw new IllegalStateException("stored design is invalid: " + problems);
            }
            return new VersionRow(rs.getInt("version"), cols,
                    ChangeType.parse(rs.getString("change_type")).orElseThrow(),
                    rs.getObject("created_at", OffsetDateTime.class));
        };
    }

    /** Serialises saves of one dataset's versions. Held until the surrounding transaction ends. */
    public void lockDataset(String dataset) {
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))::text",
                Map.of("key", "versions/" + TenantContext.require() + "/" + dataset), String.class);
    }

    public List<VersionRow> list(String dataset) {
        return jdbc.query("SELECT version, columns::text AS columns, change_type, created_at FROM dataset_versions "
                        + "WHERE tenant_id = :t AND dataset = :d ORDER BY version",
                Map.of("t", TenantContext.require(), "d", dataset), rowMapper());
    }

    public Optional<VersionRow> find(String dataset, int version) {
        return jdbc.query("SELECT version, columns::text AS columns, change_type, created_at FROM dataset_versions "
                        + "WHERE tenant_id = :t AND dataset = :d AND version = :v",
                Map.of("t", TenantContext.require(), "d", dataset, "v", version), rowMapper()).stream().findFirst();
    }

    public Optional<VersionRow> latest(String dataset) {
        return jdbc.query("SELECT version, columns::text AS columns, change_type, created_at FROM dataset_versions "
                        + "WHERE tenant_id = :t AND dataset = :d ORDER BY version DESC LIMIT 1",
                Map.of("t", TenantContext.require(), "d", dataset), rowMapper()).stream().findFirst();
    }

    /** Saves a new version after the latest one. Call inside a transaction that holds {@link #lockDataset}. */
    public int insert(String dataset, List<Column> columns, ChangeType changeType) {
        String tenant = TenantContext.require();
        Integer next = jdbc.queryForObject(
                "SELECT COALESCE(MAX(version), 0) + 1 FROM dataset_versions WHERE tenant_id = :t AND dataset = :d",
                Map.of("t", tenant, "d", dataset), Integer.class);
        jdbc.update("INSERT INTO dataset_versions (tenant_id, dataset, version, design_hash, columns, change_type) "
                        + "VALUES (:t, :d, :v, :h, CAST(:c AS jsonb), :ct)",
                Map.of("t", tenant, "d", dataset, "v", next, "h", Design.hash(columns),
                        "c", mapper.writeValueAsString(DesignJson.toMaps(columns)), "ct", changeType.json()));
        return next;
    }
}
