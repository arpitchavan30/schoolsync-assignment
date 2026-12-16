package com.arpit.schoolsync.db;

import com.arpit.schoolsync.tenant.TenantContext;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Read access to the raw rows the schools sent. Always scoped to the request's tenant. */
@Repository
public class RawRecords {

    /** Receives one raw row: its position and the raw value of each requested key (null where the key is missing). */
    @FunctionalInterface
    public interface RowSink {
        void accept(String sourceFile, int sourceRow, String[] values);
    }

    private static final int FETCH_SIZE = 10_000;

    private final JdbcTemplate jdbc;

    public RawRecords(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** A dataset exists for a tenant when it has at least one raw row. */
    public boolean datasetExists(String dataset) {
        String tenant = TenantContext.require();
        Boolean found = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM raw_records WHERE tenant_id = ? AND dataset = ?)",
                Boolean.class, tenant, dataset);
        return Boolean.TRUE.equals(found);
    }

    /**
     * Streams the dataset's rows in (source_file, source_row) order, extracting only the given keys. The keys
     * are client-supplied column names, so they are bound as parameters and never become part of the SQL text.
     */
    public void scan(String dataset, List<String> keys, RowSink sink) {
        String tenant = TenantContext.require();
        StringBuilder sql = new StringBuilder("SELECT source_file, source_row");
        for (int i = 0; i < keys.size(); i++) {
            sql.append(", row_data ->> ?");
        }
        sql.append(" FROM raw_records WHERE tenant_id = ? AND dataset = ?")
                .append(" ORDER BY source_file COLLATE \"C\", source_row");

        jdbc.execute((Connection c) -> {
            boolean autoCommit = c.getAutoCommit();
            if (autoCommit) {
                c.setAutoCommit(false); // a cursor-based fetch needs a transaction
            }
            try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
                ps.setFetchSize(FETCH_SIZE);
                int idx = 1;
                for (String key : keys) {
                    ps.setString(idx++, key);
                }
                ps.setString(idx++, tenant);
                ps.setString(idx, dataset);
                try (ResultSet rs = ps.executeQuery()) {
                    String[] values = new String[keys.size()];
                    while (rs.next()) {
                        for (int i = 0; i < values.length; i++) {
                            values[i] = rs.getString(3 + i);
                        }
                        sink.accept(rs.getString(1), rs.getInt(2), values);
                    }
                }
            } finally {
                if (autoCommit) {
                    c.commit();
                    c.setAutoCommit(true);
                }
            }
            return null;
        });
    }
}
