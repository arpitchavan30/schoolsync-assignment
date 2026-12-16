package com.arpit.schoolsync.db;

import com.arpit.schoolsync.domain.Column;
import com.arpit.schoolsync.domain.Decision;
import com.arpit.schoolsync.json.DesignJson;
import com.arpit.schoolsync.tenant.TenantContext;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Suggestions as received, with the latest check result recorded for each. */
@Repository
public class SuggestionStore {

    public record Stored(UUID id, String dataset, List<Column> design, Decision decision, JsonNode result) {}

    private final NamedParameterJdbcTemplate jdbc;
    private final JsonMapper mapper;

    public SuggestionStore(NamedParameterJdbcTemplate jdbc, JsonMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    public void insert(UUID id, String dataset, List<Column> design, Decision decision, Integer version,
            Map<String, Object> result, String approvedBy) {
        Map<String, Object> p = new HashMap<>();
        p.put("id", id);
        p.put("t", TenantContext.require());
        p.put("d", dataset);
        p.put("design", mapper.writeValueAsString(DesignJson.toMaps(design)));
        p.put("decision", decision.json());
        p.put("result", mapper.writeValueAsString(result));
        p.put("v", version);
        p.put("by", approvedBy);
        jdbc.update("INSERT INTO suggestions (id, tenant_id, dataset, design, decision, result, version, approved_by) "
                + "VALUES (:id, :t, :d, CAST(:design AS jsonb), :decision, CAST(:result AS jsonb), :v, :by)", p);
    }

    public void update(UUID id, List<Column> design, Decision decision, Integer version, Map<String, Object> result,
            String approvedBy) {
        Map<String, Object> p = new HashMap<>();
        p.put("id", id);
        p.put("t", TenantContext.require());
        p.put("design", mapper.writeValueAsString(DesignJson.toMaps(design)));
        p.put("decision", decision.json());
        p.put("result", mapper.writeValueAsString(result));
        p.put("v", version);
        p.put("by", approvedBy);
        jdbc.update("UPDATE suggestions SET design = CAST(:design AS jsonb), decision = :decision, "
                + "result = CAST(:result AS jsonb), version = :v, approved_by = :by, updated_at = now() "
                + "WHERE id = :id AND tenant_id = :t", p);
    }

    /** A suggestion of the request's tenant. Another tenant's suggestion is simply not found. */
    public Optional<Stored> find(UUID id) {
        return jdbc.query("SELECT id, dataset, design::text AS design, decision, result::text AS result "
                        + "FROM suggestions WHERE id = :id AND tenant_id = :t",
                Map.of("id", id, "t", TenantContext.require()), (rs, n) -> {
                    List<String> problems = new ArrayList<>();
                    List<Column> design = DesignJson.parseColumns(mapper.readTree(rs.getString("design")), problems);
                    if (!problems.isEmpty()) {
                        throw new IllegalStateException("stored design is invalid: " + problems);
                    }
                    Decision decision = Decision.valueOf(rs.getString("decision").toUpperCase());
                    return new Stored(rs.getObject("id", UUID.class), rs.getString("dataset"), design, decision,
                            mapper.readTree(rs.getString("result")));
                }).stream().findFirst();
    }
}
