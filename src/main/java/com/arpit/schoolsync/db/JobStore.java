package com.arpit.schoolsync.db;

import com.arpit.schoolsync.tenant.TenantContext;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** Build jobs, polled by clients through GET /jobs/{id}. */
@Repository
public class JobStore {

    public record Job(UUID id, String tenant, String dataset, int version, String status, Long received, Long loaded,
            Long rejected, String error) {}

    private final NamedParameterJdbcTemplate jdbc;

    public JobStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final RowMapper<Job> MAPPER = (rs, n) -> new Job(
            rs.getObject("id", UUID.class), rs.getString("tenant_id"), rs.getString("dataset"), rs.getInt("version"),
            rs.getString("status"), nullableLong(rs, "rows_received"), nullableLong(rs, "rows_loaded"),
            nullableLong(rs, "rows_rejected"), rs.getString("error"));

    private static Long nullableLong(java.sql.ResultSet rs, String col) throws java.sql.SQLException {
        long v = rs.getLong(col);
        return rs.wasNull() ? null : v;
    }

    public UUID create(String dataset, int version) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO build_jobs (id, tenant_id, dataset, version, status) VALUES (:id, :t, :d, :v, 'queued')",
                Map.of("id", id, "t", TenantContext.require(), "d", dataset, "v", version));
        return id;
    }

    /** A job of the request's tenant. */
    public Optional<Job> find(UUID id) {
        return jdbc.query("SELECT * FROM build_jobs WHERE id = :id AND tenant_id = :t",
                Map.of("id", id, "t", TenantContext.require()), MAPPER).stream().findFirst();
    }

    public void markRunning(UUID id) {
        jdbc.update("UPDATE build_jobs SET status = 'running', started_at = clock_timestamp() WHERE id = :id AND tenant_id = :t",
                Map.of("id", id, "t", TenantContext.require()));
    }

    /** Part of the build transaction, so "succeeded" is only ever visible together with the data. */
    public void markSucceeded(UUID id, long received, long loaded, long rejected) {
        jdbc.update("UPDATE build_jobs SET status = 'succeeded', rows_received = :r, rows_loaded = :l, "
                        + "rows_rejected = :x, error = NULL, finished_at = clock_timestamp() WHERE id = :id AND tenant_id = :t",
                Map.of("id", id, "t", TenantContext.require(), "r", received, "l", loaded, "x", rejected));
    }

    public void markFailed(UUID id, String error) {
        jdbc.update("UPDATE build_jobs SET status = 'failed', error = :e, finished_at = clock_timestamp() "
                        + "WHERE id = :id AND tenant_id = :t",
                Map.of("id", id, "t", TenantContext.require(), "e", error));
    }

    /** After a restart: jobs that were running died with the process; queued ones are returned to be run again. */
    public List<Job> recoverAfterRestart() {
        jdbc.update("UPDATE build_jobs SET status = 'failed', error = 'interrupted by a service restart', "
                + "finished_at = clock_timestamp() WHERE status = 'running'", Map.of());
        return jdbc.query("SELECT * FROM build_jobs WHERE status = 'queued' ORDER BY created_at", MAPPER);
    }
}
