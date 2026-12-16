package com.arpit.schoolsync.service;

import com.arpit.schoolsync.db.CleanReader;
import com.arpit.schoolsync.db.RawRecords;
import com.arpit.schoolsync.db.Sql;
import com.arpit.schoolsync.db.VersionStore;
import com.arpit.schoolsync.domain.Column;
import com.arpit.schoolsync.domain.Design;
import com.arpit.schoolsync.tenant.TenantContext;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * (Bonus) Switches which version readers see. The switch is one row update in one transaction, so a reader sees
 * either the old version or the new one, never a mixture. Safety checks run before it, against the built tables.
 */
@Service
public class ActivationService {

    private final RawRecords raw;
    private final VersionStore versions;
    private final CleanReader reader;
    private final BuildService builds;
    private final NamedParameterJdbcTemplate jdbc;
    private final TransactionTemplate tx;

    public ActivationService(RawRecords raw, VersionStore versions, CleanReader reader, BuildService builds,
            NamedParameterJdbcTemplate jdbc, TransactionTemplate tx) {
        this.raw = raw;
        this.versions = versions;
        this.reader = reader;
        this.builds = builds;
        this.jdbc = jdbc;
        this.tx = tx;
    }

    public Map<String, Object> activate(String dataset, String versionText) {
        int version = requireVersion(dataset, versionText);
        Optional<Integer> current = activeVersion(dataset);
        if (current.isPresent() && current.get() == version) {
            return body(dataset, version);
        }
        if (reader.resolve(dataset, version).isEmpty()) {
            UUID job = builds.createJob(dataset, version);
            builds.runNow(job, dataset, version);
        }
        CleanReader.Target next = reader.resolve(dataset, version)
                .orElseThrow(() -> Failures.conflict("build_failed", "The build of version " + version + " failed.", Map.of()));
        if (current.isPresent()) {
            CleanReader.Target old = reader.resolve(dataset, current.get()).orElse(null);
            if (old != null) {
                compare(old, next);
            }
        }
        return tx.execute(s -> {
            lock(dataset);
            Optional<Integer> now = activeVersion(dataset);
            jdbc.update("INSERT INTO active_versions (tenant_id, dataset, active_version, previous_version) "
                            + "VALUES (:t, :d, :v, NULL) ON CONFLICT (tenant_id, dataset) DO UPDATE SET "
                            + "previous_version = active_versions.active_version, active_version = :v, switched_at = now()",
                    Map.of("t", TenantContext.require(), "d", dataset, "v", version));
            return body(dataset, version);
        });
    }

    public Map<String, Object> rollback(String dataset, String versionText) {
        int version = requireVersion(dataset, versionText);
        return tx.execute(s -> {
            lock(dataset);
            Optional<Integer> now = activeVersion(dataset);
            if (now.isEmpty() || now.get() != version) {
                throw Failures.conflict("not_active", "Version " + version + " is not the active version.", Map.of());
            }
            List<Integer> prev = jdbc.queryForList("SELECT previous_version FROM active_versions WHERE tenant_id = :t "
                    + "AND dataset = :d AND previous_version IS NOT NULL",
                    Map.of("t", TenantContext.require(), "d", dataset), Integer.class);
            if (prev.isEmpty()) {
                throw Failures.conflict("nothing_to_roll_back_to", "No earlier active version exists.", Map.of());
            }
            jdbc.update("UPDATE active_versions SET active_version = previous_version, previous_version = NULL, "
                    + "switched_at = now() WHERE tenant_id = :t AND dataset = :d",
                    Map.of("t", TenantContext.require(), "d", dataset));
            return body(dataset, prev.get(0));
        });
    }

    /** Refuses when the new build loses rows the active one has, or changes a sum over the rows both loaded. */
    private void compare(CleanReader.Target old, CleanReader.Target next) {
        String o = Sql.cleanTable(old.table());
        String n = Sql.cleanTable(next.table());
        Long lost = jdbc.queryForObject("SELECT count(*) FROM " + o + " a WHERE NOT EXISTS (SELECT 1 FROM " + n
                + " b WHERE b.source_file = a.source_file AND b.source_row = a.source_row)", Map.of(), Long.class);
        if (lost != null && lost > 0) {
            throw Failures.conflict("rows_lost", lost + " row(s) loaded by the active version are rejected by version "
                    + next.version() + ".", Map.of());
        }
        List<String> differing = new ArrayList<>();
        for (Column oc : old.columns()) {
            if (!oc.type().isNumeric()) continue;
            for (Column nc : next.columns()) {
                if (!nc.type().isNumeric() || !nc.meaning().equals(oc.meaning())) continue;
                String a = Sql.ident(oc.meaning());
                Boolean differs = jdbc.queryForObject("SELECT COALESCE(sum(a." + a + "), 0) <> COALESCE(sum(b." + a
                        + "), 0) FROM " + o + " a JOIN " + n + " b ON b.source_file = a.source_file "
                        + "AND b.source_row = a.source_row", Map.of(), Boolean.class);
                if (Boolean.TRUE.equals(differs)) differing.add(oc.meaning());
            }
        }
        if (!differing.isEmpty()) {
            throw Failures.conflict("sums_differ", "The sum of " + String.join(", ", differing)
                    + " differs between the active version and version " + next.version() + ".", Map.of());
        }
    }

    private Optional<Integer> activeVersion(String dataset) {
        return jdbc.queryForList("SELECT active_version FROM active_versions WHERE tenant_id = :t AND dataset = :d",
                Map.of("t", TenantContext.require(), "d", dataset), Integer.class).stream().findFirst();
    }

    private void lock(String dataset) {
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(:k, 0))::text",
                Map.of("k", "activate/" + TenantContext.require() + "/" + dataset), String.class);
    }

    private int requireVersion(String dataset, String text) {
        if (dataset == null || !Design.DATASET_NAME.matcher(dataset).matches() || !raw.datasetExists(dataset)) {
            throw Failures.datasetNotFound(dataset);
        }
        Integer n;
        try {
            n = Integer.valueOf(text.trim());
        } catch (NumberFormatException e) {
            throw Failures.versionNotFound(dataset, text);
        }
        if (versions.find(dataset, n).isEmpty()) {
            throw Failures.versionNotFound(dataset, n);
        }
        return n;
    }

    private static Map<String, Object> body(String dataset, int version) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("dataset", dataset);
        m.put("active_version", version);
        return m;
    }
}
